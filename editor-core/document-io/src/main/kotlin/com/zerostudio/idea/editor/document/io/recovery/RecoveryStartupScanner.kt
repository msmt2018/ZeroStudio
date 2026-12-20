package com.zerostudio.idea.editor.document.io.recovery

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

data class RecoveryStartupEntry(
  /** Null means the journal is too damaged to recover its document/session identity. */
  val session: RecoverySessionDescriptor?,
  val checkpoint: RecoveryCheckpoint?,
  val checkpointValid: Boolean,
  val recoverable: Boolean,
  val reason: String?,
  val quarantinedTail: QuarantinedRecoveryTail? = null,
  val journalPath: Path? = null,
)

class RecoveryStartupScanner(
  private val directory: Path,
  private val storeFactory: (Path) -> RecoveryJournalStore,
  private val catalog: RecoverySessionCatalog,
  private val checkpointStore: RecoveryCheckpointStore,
  private val quarantineStore: RecoveryQuarantineStore? = null,
  private val integrityValidator: RecoveryIntegrityValidator = RecoveryIntegrityValidator(),
) {
  suspend fun scan(): List<RecoveryStartupEntry> {
    val descriptors = catalog.listSessions()
    val byName = descriptors.associateBy { it.sessionId }
    val journals = withContext(Dispatchers.IO) {
      if (!Files.isDirectory(directory)) emptyList()
      else Files.list(directory).use { stream ->
        stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".journal") }
          .sorted()
          .collect(java.util.stream.Collectors.toList())
      }
    }
    val result = ArrayList<RecoveryStartupEntry>(journals.size)
    for (path in journals) {
      val sessionId = path.fileName.toString().removeSuffix(".journal")
      val descriptor = byName[sessionId]
      val store = storeFactory(path)
      try {
        if (descriptor == null) {
          val integrity = integrityValidator.validate(store)
          val quarantined = if (!integrity.isValid) {
            preserveCorruptTail(path, store, integrity.lastValidSequence)
          } else null
          result += RecoveryStartupEntry(
            session = null,
            checkpoint = null,
            checkpointValid = false,
            recoverable = false,
            reason = when {
              !integrity.isValid -> integrity.failure ?: "Journal is corrupt and has no recoverable identity"
              integrity.validRecordCount == 0L -> "Journal contains no recovery records"
              else -> "Journal has valid records but no catalog identity",
            },
            quarantinedTail = quarantined,
            journalPath = path,
          )
          continue
        }

        var checkpoint: RecoveryCheckpoint? = null
        var fullReplacementSeen = false
        try {
          store.forEachRecord { record ->
            if (record.isFullReplacement) {
              fullReplacementSeen = true
              checkpoint = record.fullReplacementCheckpoint?.let { checkpointStore.readMetadata(it) }
            }
          }
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (_: Throwable) {
          // The catalog integrity report retains the valid-prefix failure.
        }
        val valid = checkpoint?.let { checkpointStore.verify(it) } ?: false
        val recoverable = descriptor.integrity.validRecordCount > 0L &&
          (!fullReplacementSeen || (checkpoint != null && valid))
        val quarantined = if (!descriptor.integrity.isValid) {
          preserveCorruptTail(path, store, descriptor.integrity.lastValidSequence)
        } else null
        result += RecoveryStartupEntry(
          session = descriptor,
          checkpoint = checkpoint,
          checkpointValid = valid,
          recoverable = recoverable,
          reason = when {
            fullReplacementSeen && (checkpoint == null || !valid) -> "Recovery checkpoint metadata or checksum failed"
            !descriptor.integrity.isValid -> descriptor.integrity.failure
            !recoverable -> "No valid recovery records"
            else -> null
          },
          quarantinedTail = quarantined,
          journalPath = path,
        )
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Throwable) {
        result += RecoveryStartupEntry(
          descriptor, null, false, false, failure.message ?: failure.javaClass.simpleName,
          journalPath = path,
        )
      } finally {
        store.close()
      }
    }
    return result
  }

  private suspend fun preserveCorruptTail(
    path: Path,
    store: RecoveryJournalStore,
    lastValidSequence: Long,
  ): QuarantinedRecoveryTail? {
    val quarantine = quarantineStore ?: return null
    return try {
      val prefixBytes = store.validPrefixBytes() ?: return null
      val preserved = quarantine.preserveTail(path, prefixBytes)
      try {
        store.truncateAfter(lastValidSequence)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        // Quarantined evidence remains available even when source compaction fails.
      }
      preserved
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      null
    }
  }
}
