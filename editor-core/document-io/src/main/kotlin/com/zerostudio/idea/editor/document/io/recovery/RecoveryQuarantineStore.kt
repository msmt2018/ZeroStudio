package com.zerostudio.idea.editor.document.io.recovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

data class QuarantinedRecoveryTail(
  val sourcePath: Path,
  val quarantinePath: Path,
  val bytesPreserved: Long,
)

/** Copies only the corrupt tail to an app-private evidence file; source journal is untouched. */
interface RecoveryQuarantineStore {
  suspend fun preserveTail(source: Path, validPrefixBytes: Long): QuarantinedRecoveryTail
}

class FileRecoveryQuarantineStore(
  private val quarantineDirectory: Path,
  private val maximumTailBytes: Long = 32L * 1024L * 1024L,
) : RecoveryQuarantineStore {
  init { require(maximumTailBytes > 0L) }

  override suspend fun preserveTail(source: Path, validPrefixBytes: Long): QuarantinedRecoveryTail =
    withContext(Dispatchers.IO) {
      require(validPrefixBytes >= 0L)
      require(Files.isRegularFile(source))
      val size = Files.size(source)
      require(validPrefixBytes <= size)
      val tailBytes = size - validPrefixBytes
      require(tailBytes <= maximumTailBytes) { "Corrupt recovery tail exceeds quarantine bound" }
      Files.createDirectories(quarantineDirectory)
      val destination = quarantineDirectory.resolve(
        source.fileName.toString() + ".corrupt-" + UUID.randomUUID(),
      )
      val temporary = destination.resolveSibling(destination.fileName.toString() + ".tmp")
      FileChannel.open(source, READ).use { input ->
        FileChannel.open(temporary, CREATE, WRITE).use { output ->
          var position = validPrefixBytes
          while (position < size) {
            val transferred = input.transferTo(position, minOf(1024L * 1024L, size - position), output)
            check(transferred > 0L) { "Unable to preserve corrupt recovery tail" }
            position += transferred
          }
          output.force(true)
        }
      }
      try {
        Files.move(temporary, destination, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
      } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        Files.move(temporary, destination, REPLACE_EXISTING)
      }
      QuarantinedRecoveryTail(source, destination, tailBytes)
    }
}