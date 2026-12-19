package com.zerostudio.idea.editor.document.io.recovery

data class RecoveryIntegrityReport(
  val validRecordCount: Long,
  val lastValidSequence: Long,
  val lastValidVersion: Long?,
  val failure: String?,
) {
  val isValid: Boolean get() = failure == null
}

class RecoveryIntegrityValidator {
  suspend fun validate(store: RecoveryJournalStore): RecoveryIntegrityReport {
    var count = 0L
    var sequence = 0L
    var version: Long? = null
    var failure: String? = null
    try {
      store.forEachRecord { record ->
        if (record.sequence != sequence + 1L) {
          failure = "Expected sequence ${sequence + 1L}, got ${record.sequence}"
          throw StopValidation()
        }
        if (version != null && record.baseVersion.value != version) {
          failure = "Revision chain mismatch at sequence ${record.sequence}"
          throw StopValidation()
        }
        sequence = record.sequence
        version = record.resultVersion.value
        count++
      }
    } catch (stop: StopValidation) {
      Unit
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (error: Throwable) {
      failure = error.message ?: error.javaClass.simpleName
    }
    return RecoveryIntegrityReport(count, sequence, version, failure)
  }

  private class StopValidation : RuntimeException()
}