package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.editor.projection.EditorSessionStateProjection
import kotlinx.coroutines.joinAll

/**
 * Lifecycle gate for the read-only EditorSession StateFlow projection.
 *
 * The projection never owns cursor/selection/viewport state; this wrapper only controls collector
 * attachment and teardown across lifecycle active intervals.
 */
public class LifecycleEditorSessionProjection(
  private val lifecycleOwner: LifecycleOwner,
  private val projection: EditorSessionStateProjection,
  private val minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
) {
  public fun attach(): LifecycleSubscription =
    LifecycleEventCollector(lifecycleOwner, minActiveState).collect {
      val handle = projection.attach(this)
      try {
        handle.jobs.joinAll()
      } finally {
        handle.close()
      }
    }
}
