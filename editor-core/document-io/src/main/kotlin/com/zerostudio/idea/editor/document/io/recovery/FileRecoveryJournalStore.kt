package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.util.concurrent.atomic.AtomicBoolean

class FileRecoveryJournalStore(
  private val path: Path,
  private val codec: RecoveryJournalCodec = RecoveryJournalCodec(),
  private val runtime: DocumentIoRuntime = DocumentIoRuntime(),
) : RecoveryJournalStore {
  private val mutex = Mutex()
  private val closed = AtomicBoolean(false)

  override suspend fun append(record: RecoveryRecord) = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.write) {
      Files.createDirectories(path.toAbsolutePath().parent)
      FileChannel.open(path, CREATE, WRITE, APPEND).use { channel ->
        val bytes = ByteBuffer.wrap(codec.encode(record))
        while (bytes.hasRemaining()) channel.write(bytes)
      }
    }
  }

  override suspend fun validPrefixBytes(): Long? = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.read) {
      if (!Files.exists(path)) return@withContext 0L
      var validBytes = 0L
      CountingInputStream(BufferedInputStream(Files.newInputStream(path))).use { input ->
        while (true) {
          currentCoroutineContext().ensureActive()
          try {
            codec.readRecord(input) ?: break
            validBytes = input.count
          } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
          } catch (_: Exception) {
            break
          }
        }
      }
      validBytes
    }
  }

  override suspend fun lastRecord(): RecoveryRecord? = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.read) {
      var last: RecoveryRecord? = null
      if (Files.exists(path)) BufferedInputStream(Files.newInputStream(path)).use { input ->
        while (true) {
          val record = codec.readRecord(input) ?: break
          last = record
        }
      }
      last
    }
  }

  override suspend fun sync() = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.write) {
      if (Files.exists(path)) FileChannel.open(path, WRITE).use { it.force(true) }
    }
  }

  override suspend fun forEachRecord(consumer: suspend (RecoveryRecord) -> Unit) = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.read) {
      if (Files.exists(path)) BufferedInputStream(Files.newInputStream(path)).use { input ->
        while (true) {
          val record = codec.readRecord(input) ?: break
          consumer(record)
        }
      }
    }
  }

  override suspend fun truncateAfter(sequence: Long) = mutex.withLock {
    ensureOpen()
    require(sequence >= 0L)
    withContext(runtime.dispatchers.write) {
      if (!Files.exists(path)) return@withContext
      val temporary = path.resolveSibling(path.fileName.toString() + ".compact.tmp")
      BufferedInputStream(Files.newInputStream(path)).use { input ->
        BufferedOutputStream(Files.newOutputStream(temporary, CREATE, WRITE, TRUNCATE_EXISTING)).use { output ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val record = try {
              codec.readRecord(input)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
              throw cancelled
            } catch (_: Exception) {
              break
            } ?: break
            if (record.sequence > sequence) break
            output.write(codec.encode(record))
          }
        }
      }
      FileChannel.open(temporary, WRITE).use { it.force(true) }
      Files.move(temporary, path, ATOMIC_MOVE, REPLACE_EXISTING)
      Unit
    }
  }

  override suspend fun delete() = mutex.withLock {
    ensureOpen()
    withContext(runtime.dispatchers.write) { Files.deleteIfExists(path); Unit }
  }

  override fun close() { closed.set(true) }
  private fun ensureOpen() { check(!closed.get()) { "Recovery journal store is closed" } }

  private class CountingInputStream(input: java.io.InputStream) : java.io.FilterInputStream(input) {
    var count: Long = 0L
      private set
    override fun read(): Int = super.read().also { if (it >= 0) count++ }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
      super.read(buffer, offset, length).also { if (it > 0) count += it.toLong() }
  }
}