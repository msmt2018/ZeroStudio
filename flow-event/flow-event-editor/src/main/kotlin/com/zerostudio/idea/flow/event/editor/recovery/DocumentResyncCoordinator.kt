package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
        session.transition(ResyncPhase.ACQUIRING)
        lease = provider.acquire(request)
          ?: return@withLock fail(session, ResyncResult.ResyncRejectionReason.SNAPSHOT_UNAVAILABLE)

        session.transition(ResyncPhase.ACQUIRED)
        session.transition(ResyncPhase.VALIDATING)
        val descriptor = lease.descriptor
        val rejection = SnapshotRevisionValidator.validate(request, descriptor)
        if (rejection != null) return@withLock fail(session, rejection)

        session.transition(ResyncPhase.INSTALLING)
        val installedState = installer.install(lease)
        if (
          installedState.documentId != descriptor.documentId ||
          installedState.streamGeneration != descriptor.streamGeneration ||
          installedState.revision != descriptor.revision ||
          installedState.sequence != descriptor.sequence
        ) {
          return@withLock fail(
            session,
            ResyncResult.ResyncRejectionReason.INSTALLATION_REJECTED,
          )
        }

        processor.installValidatedSnapshot(installedState)
        session.transition(ResyncPhase.COMPLETED)
        ResyncResult.Synchronized(installedState, descriptor)
      } catch (cancelled: CancellationException) {
        if (session.phase !in setOf(ResyncPhase.COMPLETED, ResyncPhase.CANCELLED, ResyncPhase.FAILED)) {
          session.transition(ResyncPhase.CANCELLED)
        }
        throw cancelled
      } catch (failure: Exception) {
        if (session.phase !in setOf(ResyncPhase.COMPLETED, ResyncPhase.CANCELLED, ResyncPhase.FAILED)) {
          session.transition(ResyncPhase.FAILED)
        }
        ResyncResult.Rejected(ResyncResult.ResyncRejectionReason.INSTALLATION_REJECTED)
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
}
