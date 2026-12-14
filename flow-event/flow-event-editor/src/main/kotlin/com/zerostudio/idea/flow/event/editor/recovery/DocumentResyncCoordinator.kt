package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import com.zerostudio.idea.flow.event.editor.processor.ConsumerSyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Coordinates one-at-a-time recovery for a consumer projection.
 *
 * Snapshot leases are always closed by this coordinator after installation/rejection. The
 * installer must finish copying/applying bounded snapshot data before returning.
 */
public class DocumentResyncCoordinator(
  private val processor: DocumentChangeProcessor,
  private val provider: DocumentSnapshotProvider,
  private val installer: DocumentSnapshotInstaller,
) {
  private val mutex = Mutex()

  public suspend fun resynchronize(request: DocumentResyncRequest): ResyncResult =
    mutex.withLock {
      val current = processor.state.value
      require(current.syncState != ConsumerSyncState.SYNCHRONIZED) {
        "Cannot resynchronize a consumer that is already synchronized"
      }
      require(request.documentId == current.documentId) {
        "Resync request belongs to a different document"
      }
      require(request.streamGeneration == current.streamGeneration) {
        "Resync request belongs to a stale stream generation"
      }
      require(request.lastAppliedRevision == current.revision) {
        "Resync request revision does not match the consumer cursor"
      }
      require(request.lastAppliedSequence == current.sequence) {
        "Resync request sequence does not match the consumer cursor"
      }

      val session = DocumentResyncSession(request)
      var lease: DocumentSnapshotLease? = null
      try {
        withTimeout(request.timeoutMillis) {
          session.transition(ResyncPhase.ACQUIRING)
          lease = provider.acquire(request)
          if (lease == null) {
            return@withTimeout fail(
              session,
              ResyncResult.ResyncRejectionReason.SNAPSHOT_UNAVAILABLE,
            )
          }

          session.transition(ResyncPhase.ACQUIRED)
          session.transition(ResyncPhase.VALIDATING)
          val descriptor = checkNotNull(lease).descriptor
          val rejection = SnapshotRevisionValidator.validate(request, descriptor)
          if (rejection != null) return@withTimeout fail(session, rejection)

          session.transition(ResyncPhase.INSTALLING)
          val installedState = installer.install(checkNotNull(lease))
          if (
            installedState.documentId != descriptor.documentId ||
            installedState.streamGeneration != descriptor.streamGeneration ||
            installedState.revision != descriptor.revision ||
            installedState.sequence != descriptor.sequence
          ) {
            return@withTimeout fail(
              session,
              ResyncResult.ResyncRejectionReason.INSTALLATION_REJECTED,
            )
          }

          processor.installValidatedSnapshot(installedState)
          session.transition(ResyncPhase.COMPLETED)
          ResyncResult.Synchronized(installedState, descriptor)
        }
      } catch (timeout: TimeoutCancellationException) {
        if (session.phase !in TERMINAL_PHASES) session.transition(ResyncPhase.FAILED)
        ResyncResult.Rejected(ResyncResult.ResyncRejectionReason.TIMEOUT)
      } catch (cancelled: CancellationException) {
        if (session.phase !in TERMINAL_PHASES) session.transition(ResyncPhase.CANCELLED)
        throw cancelled
      } catch (failure: Exception) {
        if (session.phase !in TERMINAL_PHASES) session.transition(ResyncPhase.FAILED)
        ResyncResult.Rejected(ResyncResult.ResyncRejectionReason.RECOVERY_FAILED)
      } finally {
        lease?.close()
      }
    }

  private fun fail(
    session: DocumentResyncSession,
    reason: ResyncResult.ResyncRejectionReason,
  ): ResyncResult.Rejected {
    session.transition(ResyncPhase.FAILED)
    return ResyncResult.Rejected(reason)
  }

  private companion object {
    val TERMINAL_PHASES = setOf(
      ResyncPhase.COMPLETED,
      ResyncPhase.CANCELLED,
      ResyncPhase.FAILED,
    )
  }
}
