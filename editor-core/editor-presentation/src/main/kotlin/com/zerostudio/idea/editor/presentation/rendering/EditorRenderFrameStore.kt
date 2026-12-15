package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * A single-editor, bounded hand-off point for immutable visible render frames.
 *
 * The store retains at most one [EditorDrawFrame]. A session token fences asynchronous
 * layout/render producers after document switches or surface re-attachment. Within one
 * session, document versions must be monotonic and frame generations must increase for
 * repeated frames of the same document version.
 *
 * Publication observation is push-based. A subscription captures its initial snapshot in
 * the same critical section in which it is registered, so a frame cannot be lost between
 * reading the initial state and attaching the observer. Notifications are dispatched after
 * releasing the store lock. They represent latest-state changes rather than a durable event
 * log: under contention an observer may skip an intermediate frame, but its revision is
 * monotonic and it will not be delivered an older revision after a newer one.
 *
 * The store does not own document text, layout, scheduling, Compose state, or lifecycle.
 * Its host attaches/detaches the session and publishes frames produced from bounded
 * snapshots. Consumers should take a snapshot during the draw phase and never retain it
 * beyond the frame they are rendering.
 */
class EditorRenderFrameStore {
  private val lock = Any()
  private var nextSessionGeneration = 0L
  private var nextObserverId = 0L
  private var stateRevision = 0L
  private var activeSession: EditorRenderSession? = null
  private var latestFrame: EditorDrawFrame? = null
  private val observers = LinkedHashMap<Long, ObserverRegistration>()

  /**
   * Starts a fresh rendering session for [documentId], invalidating every previous token
   * and dropping the prior frame so a different document cannot flash stale content.
   */
  fun attach(documentId: DocumentId): EditorRenderSession {
    val attached = synchronized(lock) {
      nextSessionGeneration = Math.addExact(nextSessionGeneration, 1L)
      stateRevision = Math.addExact(stateRevision, 1L)
      val session = EditorRenderSession(documentId, nextSessionGeneration)
      activeSession = session
      latestFrame = null
      session to observerNotificationsLocked()
    }
    dispatch(attached.second)
    return attached.first
  }

  /**
   * Publishes a complete immutable frame if its session and revision are still current.
   *
   * Returns false for detached/replaced sessions, regressing document versions, or
   * duplicate/regressing frame generations at the same document version.
   */
  fun publish(session: EditorRenderSession, frame: EditorDrawFrame): Boolean {
    val notifications = synchronized(lock) {
      if (activeSession !== session) return@synchronized null
      if (frame.documentId != session.documentId) return@synchronized null

      val current = latestFrame
      if (current != null) {
        val candidateVersion = frame.documentVersion.value
        val currentVersion = current.documentVersion.value
        if (candidateVersion < currentVersion) return@synchronized null
        if (candidateVersion == currentVersion && frame.generation <= current.generation) {
          return@synchronized null
        }
      }

      latestFrame = frame
      stateRevision = Math.addExact(stateRevision, 1L)
      observerNotificationsLocked(session)
    } ?: return false

    dispatch(notifications)
    return true
  }

  /** Returns true only for the exact attachment token currently owned by this store. */
  fun isCurrentSession(session: EditorRenderSession): Boolean = synchronized(lock) {
    activeSession === session
  }

  /** Returns the current frame only to the session that owns it. */
  fun snapshot(session: EditorRenderSession): EditorDrawFrame? = synchronized(lock) {
    if (activeSession !== session) null else latestFrame
  }

  /** Returns a revisioned state snapshot, including explicit stale-session information. */
  fun stateSnapshot(session: EditorRenderSession): Snapshot = synchronized(lock) {
    snapshotLocked(session)
  }

  /**
   * Observes latest frame state without polling.
   *
   * Registration and [Observation.initialSnapshot] capture are atomic with respect to
   * attach/publish/detach. The callback is invoked outside the store lock and serialized
   * per observer. Closing the returned observation prevents any later callback delivery.
   */
  fun observe(
    session: EditorRenderSession,
    observer: (Snapshot) -> Unit,
  ): Observation {
    val registered = synchronized(lock) {
      nextObserverId = Math.addExact(nextObserverId, 1L)
      val registration = ObserverRegistration(session, observer)
      observers[nextObserverId] = registration
      RegisteredObservation(snapshotLocked(session), nextObserverId, registration)
    }
    return ObservationHandle(registered.initialSnapshot) {
      closeObserver(registered.observerId, registered.registration)
    }
  }

  /**
   * Ends [session] and releases its retained frame. A stale detach cannot detach a newer
   * session, which is important when close/reopen callbacks race.
   */
  fun detach(session: EditorRenderSession): Boolean {
    val notifications = synchronized(lock) {
      if (activeSession !== session) return@synchronized null
      activeSession = null
      latestFrame = null
      stateRevision = Math.addExact(stateRevision, 1L)
      observerNotificationsLocked(session)
    } ?: return false

    dispatch(notifications)
    return true
  }

  /** Bounded state useful for diagnostics and deterministic lifecycle tests. */
  fun statistics(): Statistics = synchronized(lock) {
    Statistics(
      isAttached = activeSession != null,
      documentId = activeSession?.documentId,
      sessionGeneration = activeSession?.generation,
      hasFrame = latestFrame != null,
      documentVersion = latestFrame?.documentVersion,
      frameGeneration = latestFrame?.generation,
      observerCount = observers.size,
    )
  }

  private fun snapshotLocked(session: EditorRenderSession): Snapshot {
    val current = activeSession === session
    return Snapshot(
      session = session,
      revision = stateRevision,
      isCurrentSession = current,
      frame = if (current) latestFrame else null,
    )
  }

  private fun observerNotificationsLocked(
    onlySession: EditorRenderSession? = null,
  ): List<Notification> =
    observers.values.asSequence()
      .filter { onlySession == null || it.session === onlySession }
      .map { registration -> Notification(registration, snapshotLocked(registration.session)) }
      .toList()

  private fun dispatch(notifications: List<Notification>) {
    notifications.forEach { it.registration.deliver(it.snapshot) }
  }

  private fun closeObserver(id: Long, registration: ObserverRegistration) {
    registration.close()
    synchronized(lock) {
      if (observers[id] === registration) observers.remove(id)
    }
  }

  private data class RegisteredObservation(
    val initialSnapshot: Snapshot,
    val observerId: Long,
    val registration: ObserverRegistration,
  )

  private data class Notification(
    val registration: ObserverRegistration,
    val snapshot: Snapshot,
  )

  private class ObserverRegistration(
    val session: EditorRenderSession,
    private val observer: (Snapshot) -> Unit,
  ) {
    private val deliveryLock = Any()
    private var active = true
    private var lastDeliveredRevision = Long.MIN_VALUE

    fun deliver(snapshot: Snapshot) = synchronized(deliveryLock) {
      if (!active || snapshot.revision <= lastDeliveredRevision) return@synchronized
      lastDeliveredRevision = snapshot.revision
      try {
        observer(snapshot)
      } catch (failure: Exception) {
        // Observer failures must not make a completed frame publication appear to fail.
        Thread.currentThread().uncaughtExceptionHandler
          ?.uncaughtException(Thread.currentThread(), failure)
      }
    }

    fun close() = synchronized(deliveryLock) {
      active = false
    }
  }

  data class Snapshot(
    val session: EditorRenderSession,
    val revision: Long,
    val isCurrentSession: Boolean,
    val frame: EditorDrawFrame?,
  ) {
    init {
      require(revision >= 0L)
      require(isCurrentSession || frame == null) {
        "A stale rendering session cannot expose a retained frame"
      }
    }
  }

  interface Observation : AutoCloseable {
    val initialSnapshot: Snapshot
  }

  private class ObservationHandle(
    override val initialSnapshot: Snapshot,
    private val onClose: () -> Unit,
  ) : Observation {
    private val closeLock = Any()
    private var closed = false

    override fun close() {
      val shouldClose = synchronized(closeLock) {
        if (closed) false else {
          closed = true
          true
        }
      }
      if (shouldClose) onClose()
    }
  }

  data class Statistics(
    val isAttached: Boolean,
    val documentId: DocumentId?,
    val sessionGeneration: Long?,
    val hasFrame: Boolean,
    val documentVersion: DocumentVersion?,
    val frameGeneration: Long?,
    val observerCount: Int,
  )
}

/** Opaque identity for one attachment of a document to an editor rendering surface. */
class EditorRenderSession internal constructor(
  val documentId: DocumentId,
  val generation: Long,
) {
  init {
    require(generation > 0L)
  }
}
