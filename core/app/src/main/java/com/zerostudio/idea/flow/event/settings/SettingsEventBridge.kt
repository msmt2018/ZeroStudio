package com.zerostudio.idea.flow.event.settings

import com.zerostudio.idea.flow.event.contracts.settings.SettingsEvent
import com.zerostudio.idea.flow.event.contracts.settings.SettingsTopics
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import com.zerostudio.idea.managers.PreferenceFlowEventSink
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Application adapter from PreferenceManager's value-free mutation sink to SettingsTopics.
 * Events carry setting keys and revisions only; consumers re-read authoritative values.
 */
@Singleton
class SettingsEventBridge @Inject constructor(
  private val runtime: ApplicationEventRuntime,
) : PreferenceFlowEventSink {
  private val pendingEvents = Channel<SettingsEvent>(capacity = EVENT_QUEUE_CAPACITY)
  private val revisionClock = SettingsEventRevisionClock()
  private val enqueueLock = Any()
  private var running = false

  /**
   * Attaches after the Flow subscriber is active, then forwards persisted preference mutations.
   *
   * The legacy EventBus remains in place for consumers not yet migrated. Preference values are
   * intentionally excluded from the typed event payload.
   */
  internal suspend fun run(
    setPreferenceFlowEventSink: (PreferenceFlowEventSink?) -> Unit,
    onEvent: suspend (SettingsEvent) -> Unit,
    onStarted: () -> Unit = {},
  ) {
    synchronized(this) {
      check(!running) { "Settings event bridge can only be started once" }
      running = true
    }

    var subscription: SubscriptionHandle? = null
    var sinkAttached = false
    try {
      val domain = runtime.applicationDomain()
      subscription =
        domain.subscribe(
          topic = SettingsTopics.events,
          options = SubscriptionOptions<SettingsEvent>(start = CoroutineStart.UNDISPATCHED),
        ) { envelope ->
          onEvent(envelope.payload)
        }
      sinkAttached = true
      setPreferenceFlowEventSink(this)
      onStarted()

      for (event in pendingEvents) {
        val result =
          domain.publish(
            topic = SettingsTopics.events,
            event = event,
            metadata =
              EventMetadata(
                source = SOURCE,
                scopeId = ScopeId(domain.scope.id.value),
                schemaVersion = SettingsTopics.events.schemaVersion,
              ),
          )
        if (result !is ScopedDeliveryResult.Accepted) {
          logger.warn("Settings event was not fully delivered: {}", result)
        }
      }
    } finally {
      if (sinkAttached) {
        setPreferenceFlowEventSink(null)
      }
      pendingEvents.close()
      subscription?.let { handle ->
        withContext(NonCancellable) { handle.cancelAndJoin() }
      }
    }
  }

  override fun onPreferenceChanged(key: String) {
    enqueue { revisionClock.preferenceChanged(key) }
  }

  override fun onPreferenceRemoved(key: String) {
    enqueue { revisionClock.preferenceRemoved(key) }
  }

  private fun enqueue(createEvent: () -> SettingsEvent) {
    synchronized(enqueueLock) {
      val event =
        try {
          createEvent()
        } catch (failure: IllegalArgumentException) {
          logger.error("Invalid preference key; no typed settings event was emitted", failure)
          return
        }
      val result = pendingEvents.trySend(event)
      if (result.isFailure) {
        val failure = result.exceptionOrNull()
        if (failure != null) {
          logger.error(
            "Settings event queue is unavailable; preference event was not emitted",
            failure,
          )
          return
        }

        while (pendingEvents.tryReceive().isSuccess) {
          // A snapshot marker replaces mutations that are no longer individually deliverable.
        }
        val recoveryResult = pendingEvents.trySend(revisionClock.snapshotChanged())
        if (recoveryResult.isFailure) {
          logger.error(
            "Settings snapshot recovery event was not queued",
            recoveryResult.exceptionOrNull()
              ?: IllegalStateException("Settings event queue rejected a snapshot marker"),
          )
        } else {
          logger.warn("Settings event queue overflowed; coalesced pending mutations into a snapshot")
        }
      }
    }
  }

  private companion object {
    const val EVENT_QUEUE_CAPACITY = 64
    const val SOURCE = "preference-manager"
    val logger = LoggerFactory.getLogger(SettingsEventBridge::class.java)
  }
}
