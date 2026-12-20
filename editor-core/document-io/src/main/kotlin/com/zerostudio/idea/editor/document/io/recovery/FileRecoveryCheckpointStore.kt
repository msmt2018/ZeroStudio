package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.internal.ChecksumEngine
import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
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
  private val runtime: DocumentIoRuntime = DocumentIoRuntime(),
) : RecoveryCheckpointStore {
  init { require(readBufferBytes > 0) }

  override suspend fun write(
    snapshot: DocumentSnapshot,
    metadata: DocumentInitialMetadata,
    journalSequence: Long,
  ): RecoveryCheckpoint = withContext(runtime.dispatchers.write) {
    require(journalSequence >= 0L)
    Files.createDirectories(directory)
    val base = "${snapshot.documentId.value}-${snapshot.version.value}-${journalSequence}-${System.nanoTime()}"
    val destination = directory.resolve("$base.checkpoint")
    val temporary = directory.resolve("$base.tmp")
    try {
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
        lineTerminatorCount = metadata.lineEndingMap.lineTerminatorCount,
        lineEndingPackedBytes = metadata.lineEndingMap.packedBytes(),
        outputCharsetName = metadata.encoding.outputEncoding.canonicalName,
        outputBomName = metadata.encoding.outputBom.name,
        preserveMixedLineEndings = metadata.preserveMixedLineEndings,
      )
      writeMetadata(checkpoint)
      checkpoint
    } catch (failure: Throwable) {
      Files.deleteIfExists(temporary)
      Files.deleteIfExists(destination)
      val sidecar = metadataPath(destination)
      Files.deleteIfExists(sidecar)
      Files.deleteIfExists(sidecar.resolveSibling(sidecar.fileName.toString() + ".tmp"))
      throw failure
    }
  }

  override suspend fun openContent(checkpoint: RecoveryCheckpoint): java.io.InputStream =
    withContext(runtime.dispatchers.read) { FileInputStream(checkpoint.contentPath) }

  override suspend fun verify(checkpoint: RecoveryCheckpoint): Boolean = withContext(runtime.dispatchers.read) {
    val file = java.nio.file.Paths.get(checkpoint.contentPath)
    if (!Files.isRegularFile(file) || Files.size(file) != checkpoint.contentBytes) return@withContext false
    val (hash, bytes) = ChecksumEngine().sha256(Files.newInputStream(file))
    bytes == checkpoint.contentBytes && hash == checkpoint.sha256
  }

  override suspend fun delete(checkpoint: RecoveryCheckpoint) = withContext(runtime.dispatchers.write) {
    Files.deleteIfExists(java.nio.file.Paths.get(checkpoint.contentPath))
    Files.deleteIfExists(metadataPath(java.nio.file.Paths.get(checkpoint.contentPath)))
    Unit
  }

  override suspend fun readMetadata(contentPath: String): RecoveryCheckpoint? = withContext(runtime.dispatchers.read) {
    val path = metadataPath(java.nio.file.Paths.get(contentPath))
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
      val lineCount = input.readLong()
      val packedLength = input.readInt()
      require(lineCount >= 0L && packedLength in 0..MAX_PACKED_BYTES && packedLength.toLong() == (lineCount + 3L) / 4L)
      val packed = ByteArray(packedLength)
      input.readFully(packed)
      val outputCharset = input.readUTF()
      val outputBom = input.readUTF()
      val preserveMixedLineEndings = input.readBoolean()
      RecoveryCheckpoint(
        documentId, version, sourceUri, revision, sequence, contentPath, bytes,
        hash, charset, bom, finalNewline, lineCount, packed,
        outputCharset, outputBom, preserveMixedLineEndings,
      )
    }
  }

  private fun writeMetadata(checkpoint: RecoveryCheckpoint) {
    val destination = metadataPath(java.nio.file.Paths.get(checkpoint.contentPath))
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
        output.writeLong(checkpoint.lineTerminatorCount)
        output.writeInt(checkpoint.lineEndingPackedBytes.size)
        output.write(checkpoint.lineEndingPackedBytes)
        output.writeUTF(checkpoint.outputCharsetName)
        output.writeUTF(checkpoint.outputBomName)
        output.writeBoolean(checkpoint.preserveMixedLineEndings)
      output.flush()
      file.fd.sync()
    }
    moveCommitted(temporary, destination)
  }

  private fun metadataPath(content: Path): Path = content.resolveSibling(content.fileName.toString() + ".meta")

  private fun moveCommitted(source: Path, destination: Path) {
    Files.move(source, destination, ATOMIC_MOVE, REPLACE_EXISTING)
  }

  companion object {
    private const val META_MAGIC = 0x5A524350
    private const val META_VERSION = 2
    private const val MAX_PACKED_BYTES = 256 * 1024 * 1024
  }
}