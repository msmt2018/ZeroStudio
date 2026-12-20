package com.zerostudio.idea.editorcore.event

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android host lifecycle facts. A host is represented by an opaque caller-owned ID; the event
 * never retains Activity, Fragment, View, LifecycleOwner or Context instances.
 */
data class AndroidHostLifecycleChanged(
  val hostId: String,
  val transition: Transition,
) : EditorDomainEvent {
  override val documentId: DocumentId? = null
  override val documentVersion: DocumentVersion? = null

  init {
    require(hostId.isNotBlank() && hostId.length <= MAX_HOST_ID_LENGTH)
  }

  enum class Transition { CREATED, STARTED, RESUMED, PAUSED, STOPPED, DESTROYED }

  companion object {
    const val MAX_HOST_ID_LENGTH = 128
  }
}

/**
 * Bridges Android Lifecycle callbacks into the shared Flow Event topic.
 *
 * Lifecycle callbacks are synchronous, so this adapter uses tryPublish and reports every
 * admission result to the caller. It never blocks the main thread or silently claims delivery.
 * The observer does not self-register: its owner must add/remove it with the host Lifecycle.
 */
class AndroidEditorLifecycleEventObserver(
  private val hub: EditorEventHub,
  private val hostId: String,
  private val scopeId: ScopeId = EditorEventScopes.host(hostId),
  private val onDeliveryResult: (DeliveryResult) -> Unit,
) : LifecycleEventObserver {
  init {
    require(hostId.isNotBlank() && hostId.length <= AndroidHostLifecycleChanged.MAX_HOST_ID_LENGTH)
  }

  override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
    val transition = when (event) {
      Lifecycle.Event.ON_CREATE -> AndroidHostLifecycleChanged.Transition.CREATED
      Lifecycle.Event.ON_START -> AndroidHostLifecycleChanged.Transition.STARTED
      Lifecycle.Event.ON_RESUME -> AndroidHostLifecycleChanged.Transition.RESUMED
      Lifecycle.Event.ON_PAUSE -> AndroidHostLifecycleChanged.Transition.PAUSED
      Lifecycle.Event.ON_STOP -> AndroidHostLifecycleChanged.Transition.STOPPED
      Lifecycle.Event.ON_DESTROY -> AndroidHostLifecycleChanged.Transition.DESTROYED
      Lifecycle.Event.ON_ANY -> return
    }
    onDeliveryResult(hub.tryPublish(AndroidHostLifecycleChanged(hostId, transition), scopeId))
  }
}

/**
 * Registers a managed editor-event subscription only while the Android lifecycle is STARTED.
 *
 * The supplied CoroutineScope remains caller-owned. Cancelling the returned Job stops collection
 * and joins the Flow Event subscription before the lifecycle block releases its resources.
 */
fun EditorEventHub.subscribeWhileStarted(
  lifecycle: Lifecycle,
  ownerScope: CoroutineScope,
  scopeId: ScopeId,
  options: SubscriptionOptions<EditorDomainEvent> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<EditorDomainEvent>) -> Unit,
): Job = ownerScope.launch {
  lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
    val subscription: SubscriptionHandle = subscribe(scopeId, options, handler)
    try {
      awaitCancellation()
    } finally {
      withContext(NonCancellable) {
        subscription.cancelAndJoin()
      }
    }
  }
}
