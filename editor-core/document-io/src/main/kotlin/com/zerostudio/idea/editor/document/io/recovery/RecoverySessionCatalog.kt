package com.zerostudio.idea.editor.document.io.recovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

data class RecoverySessionDescriptor(
  val sessionId: String,
  val documentId: String,
  val sourceUri: String,
  val lastSequence: Long,
  val lastVersion: Long?,
  val integrity: RecoveryIntegrityReport,
)

interface RecoverySessionCatalog {
  suspend fun listSessions(): List<RecoverySessionDescriptor>
  suspend fun find(sessionId: String): RecoverySessionDescriptor?
}

class FileRecoverySessionCatalog(
  private val directory: Path,
  private val storeFactory: (Path) -> RecoveryJournalStore,
  private val validator: RecoveryIntegrityValidator = RecoveryIntegrityValidator(),
) : RecoverySessionCatalog {
  override suspend fun listSessions(): List<RecoverySessionDescriptor> {
    val journals = withContext(Dispatchers.IO) {
      if (!Files.isDirectory(directory)) emptyList()
      else Files.list(directory).use { stream ->
        stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".journal") }
          .collect(java.util.stream.Collectors.toList())
      }
    }
    val result = ArrayList<RecoverySessionDescriptor>(journals.size)
    for (path in journals) {
      val store = storeFactory(path)
      try {
        val integrity = validator.validate(store)
        var first: RecoveryRecord? = null
        var last: RecoveryRecord? = null
        try {
          store.forEachRecord { record ->
            if (first == null) first = record
            last = record
          }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (_: Throwable) {
          // Keep the valid prefix visible; the integrity report carries the corruption reason.
        }
        val initial = first ?: continue
        val latest = last ?: initial
        result += RecoverySessionDescriptor(
          sessionId = path.fileName.toString().removeSuffix(".journal"),
          documentId = initial.documentId.value,
          sourceUri = initial.sourceUri,
          lastSequence = latest.sequence,
          lastVersion = latest.resultVersion.value,
          integrity = integrity,
        )
      } finally {
        store.close()
      }
    }
    return result
  }

  override suspend fun find(sessionId: String): RecoverySessionDescriptor? {
    require(sessionId.isNotBlank())
    return listSessions().firstOrNull { it.sessionId == sessionId }
  }
}