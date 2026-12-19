package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.internal.ChecksumEngine
import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import com.zerostudio.idea.editor.document.io.metadata.LineEndingMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class FileRecoveryCheckpointStore(
  private val directory: Path,
  private val readBufferBytes: Int = 256 * 1024,
) : RecoveryCheckpointStore {
  init { require(readBufferBytes > 0) }

  override suspend fun write(
    snapshot: DocumentSnapshot,
    metadata: DocumentInitialMetadata,
    journalSequence: Long,
  ): RecoveryCheckpoint = withContext(Dispatchers.IO) {
    require(journalSequence >= 0L)
    Files.createDirectories(directory)
    val base = "${snapshot.documentId.value}-${snapshot.version.value}"
    val destination = directory.resolve("$base.checkpoint")
    val temporary = directory.resolve("$base.${System.nanoTime()}.tmp")
    val digest = MessageDigest.getInstance("SHA-256")
    var offset = 0L
    var bytesWritten = 0L
    FileOutputStream(temporary.toFile()).use { output ->
      while (offset < snapshot.byteLength) {
        coroutineContext.ensureActive()
        val chunk = snapshot.read(
          TextRange(TextOffset(offset), TextOffset(snapshot.byteLength)),
          readBufferBytes,
        )
        check(chunk.range.end.byteOffset > offset) { "Checkpoint snapshot read made no progress" }
        val bytes = chunk.text.toByteArray(Charsets.UTF_8)
        output.write(bytes)
        digest.update(bytes)
        bytesWritten = Math.addExact(bytesWritten, bytes.size.toLong())
        offset = chunk.range.end.byteOffset
      }
      output.flush()
      output.fd.sync()
    }
    moveCommitted(temporary, destination)
    val checkpoint = RecoveryCheckpoint(
      documentId = snapshot.documentId,
      documentVersion = snapshot.version,
      sourceUri = metadata.resource.uri.toString(),
      sourceBaseRevision = metadata.resource.providerRevision,
      journalSequence = journalSequence,
      contentPath = destination.toString(),
      contentBytes = bytesWritten,
      sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) },
      charsetName = metadata.encoding.sourceEncoding.canonicalName,
      bomName = metadata.encoding.sourceBom.name,
      hasFinalNewline = metadata.hasFinalNewline,
      lineEndingRuns = metadata.lineEndingMap.runs,
    )
    writeMetadata(checkpoint)
    checkpoint
  }

  override suspend fun openContent(checkpoint: RecoveryCheckpoint): java.io.InputStream =
    withContext(Dispatchers.IO) { FileInputStream(checkpoint.contentPath) }

  override suspend fun verify(checkpoint: RecoveryCheckpoint): Boolean = withContext(Dispatchers.IO) {
    val file = Path.of(checkpoint.contentPath)
    if (!Files.isRegularFile(file) || Files.size(file) != checkpoint.contentBytes) return@withContext false
    val (hash, bytes) = ChecksumEngine().sha256(Files.newInputStream(file))
    bytes == checkpoint.contentBytes && hash == checkpoint.sha256
  }

  override suspend fun delete(checkpoint: RecoveryCheckpoint) = withContext(Dispatchers.IO) {
    Files.deleteIfExists(Path.of(checkpoint.contentPath))
    Files.deleteIfExists(metadataPath(Path.of(checkpoint.contentPath)))
  }

  override suspend fun readMetadata(contentPath: String): RecoveryCheckpoint? = withContext(Dispatchers.IO) {
    val path = metadataPath(Path.of(contentPath))
    if (!Files.isRegularFile(path)) return@withContext null
    DataInputStream(Files.newInputStream(path)).use { input ->
      if (input.readInt() != META_MAGIC || input.readInt() != META_VERSION) return@withContext null
      val documentId = DocumentId(input.readUTF())
      val version = DocumentVersion(input.readLong())
      val sourceUri = input.readUTF()
      val revision = if (input.readBoolean()) input.readUTF() else null
      val sequence = input.readLong()
      val bytes = input.readLong()
      val hash = input.readUTF()
      val charset = input.readUTF()
      val bom = input.readUTF()
      val finalNewline = when (input.readByte().toInt()) {
        -1 -> null
        0 -> false
        1 -> true
        else -> throw IllegalArgumentException("Invalid final-newline flag")
      }
      val runCount = input.readInt()
      require(runCount in 0..MAX_RUNS)
      val runs = ArrayList<LineEndingMap.Run>(runCount)
      repeat(runCount) {
        val kind = LineEndingKind.entries[input.readInt()]
        runs += LineEndingMap.Run(kind, input.readLong())
      }
      RecoveryCheckpoint(
        documentId, version, sourceUri, revision, sequence, contentPath, bytes,
        hash, charset, bom, finalNewline, runs,
      )
    }
  }

  private fun writeMetadata(checkpoint: RecoveryCheckpoint) {
    val destination = metadataPath(Path.of(checkpoint.contentPath))
    val temporary = destination.resolveSibling(destination.fileName.toString() + ".tmp")
    FileOutputStream(temporary.toFile()).use { file ->
      val output = DataOutputStream(file)
        output.writeInt(META_MAGIC)
        output.writeInt(META_VERSION)
        output.writeUTF(checkpoint.documentId.value)
        output.writeLong(checkpoint.documentVersion.value)
        output.writeUTF(checkpoint.sourceUri)
        output.writeBoolean(checkpoint.sourceBaseRevision != null)
        checkpoint.sourceBaseRevision?.let(output::writeUTF)
        output.writeLong(checkpoint.journalSequence)
        output.writeLong(checkpoint.contentBytes)
        output.writeUTF(checkpoint.sha256)
        output.writeUTF(checkpoint.charsetName)
        output.writeUTF(checkpoint.bomName)
        output.writeByte(if (checkpoint.hasFinalNewline == null) -1 else if (checkpoint.hasFinalNewline) 1 else 0)
        output.writeInt(checkpoint.lineEndingRuns.size)
        checkpoint.lineEndingRuns.forEach {
          output.writeInt(it.kind.ordinal)
          output.writeLong(it.lineCount)
        }
      output.flush()
      file.fd.sync()
    }
    moveCommitted(temporary, destination)
  }

  private fun metadataPath(content: Path): Path = content.resolveSibling(content.fileName.toString() + ".meta")

  private fun moveCommitted(source: Path, destination: Path) {
    try { Files.move(source, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
    catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(source, destination, REPLACE_EXISTING) }
  }

  companion object {
    private const val META_MAGIC = 0x5A524350
    private const val META_VERSION = 1
    private const val MAX_RUNS = 10_000_000
  }
}