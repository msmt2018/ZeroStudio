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
    var sequence: Long? = null
    var version: Long? = null
    var failure: String? = null
    try {
      store.forEachRecord { record ->
        val previousSequence = sequence
        if (record.sequence <= 0L || (previousSequence != null && record.sequence != previousSequence + 1L)) {
          failure = "Recovery sequence is not contiguous at ${record.sequence}"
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
    return RecoveryIntegrityReport(count, sequence ?: 0L, version, failure)
  }

  private class StopValidation : RuntimeException()
}