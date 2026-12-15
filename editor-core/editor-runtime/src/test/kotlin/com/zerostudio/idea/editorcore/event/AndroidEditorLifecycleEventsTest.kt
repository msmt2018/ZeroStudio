package com.zerostudio.idea.editorcore.event

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidEditorLifecycleEventsTest {
  @Test
  fun observerPublishesLifecycleFactToHostScopeAndSurfacesAdmission() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val hostId = "editor-host-test"
    val scope = EditorEventScopes.host(hostId)
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      hub.events(scope).first().payload
    }
    var admission: DeliveryResult? = null
    val observer = AndroidEditorLifecycleEventObserver(
      hub = hub,
      hostId = hostId,
      scopeId = scope,
      onDeliveryResult = { admission = it },
    )

    observer.onStateChanged(unusedOwner, Lifecycle.Event.ON_START)

    assertEquals(
      AndroidHostLifecycleChanged(hostId, AndroidHostLifecycleChanged.Transition.STARTED),
      received.await(),
    )
    assertTrue(admission is DeliveryResult.Accepted)

    hub.close()
    core.close()
  }

  @Test
  fun onAnyDoesNotPublishOrReportAnAdmission() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    var callbackCount = 0
    val observer = AndroidEditorLifecycleEventObserver(
      hub = hub,
      hostId = "editor-host-any",
      onDeliveryResult = { callbackCount++ },
    )

    observer.onStateChanged(unusedOwner, Lifecycle.Event.ON_ANY)

    assertEquals(0, callbackCount)
    hub.close()
    core.close()
  }

  private companion object {
    val unusedOwner = object : LifecycleOwner {
      override val lifecycle: Lifecycle
        get() = error("Lifecycle source is not inspected by the observer")
    }
  }
}
