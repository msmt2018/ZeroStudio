package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel

/**
 * A single-consumer, conflated bridge from render invalidation requests to Compose frame ticks.
 *
 * The pipeline's requestFrame callback may call [requestFrame] from any thread. Requests are
 * coalesced so a burst cannot grow an unbounded queue; the latest generation is delivered at the
 * next Compose frame boundary. The bridge does not perform layout, snapshot reads or painting.
 *
 * The queue is host-lifetime scoped and must be closed when its Compose consumer is disposed.
 * Create one queue per independently scheduled render surface.
 */
class EditorComposeFrameRequestQueue : AutoCloseable {
  private val requests = Channel<Long>(capacity = Channel.CONFLATED)

  /**
   * Enqueues [generation] for the next frame tick.
   *
   * Returns false if the consumer has already been closed. A conflated request can replace an
   * older pending generation; consumers must invalidate/build from the pipeline's current state.
   */
  fun requestFrame(generation: Long): Boolean {
    require(generation > 0L) { "Frame generation must be positive" }
    return requests.trySend(generation).isSuccess
  }

  internal suspend fun receiveRequest(): Long? = requests.receiveCatching().getOrNull()

  override fun close() {
    requests.close()
  }
}

/**
 * Dispatches conflated render requests on Compose's frame clock.
 *
 * [onFrame] is invoked on the composition's frame thread after [withFrameNanos] reaches a frame
 * boundary. It should perform only bounded frame-thread work (or enqueue preparation elsewhere);
 * suspendable document/layout preparation belongs in a caller-owned coroutine. Callback failures
 * are reported and do not permanently terminate the request loop. Cancellation is propagated.
 *
 * This effect owns only the queue consumer. It neither attaches/detaches a render session nor
 * creates the pipeline, and it does not observe/publish frame state.
 */
@Composable
fun EditorComposeFrameClockEffect(
  queue: EditorComposeFrameRequestQueue,
  onFrame: (generation: Long, frameTimeNanos: Long) -> Unit,
  onFrameFailure: (Exception) -> Unit = {},
) {
  val latestOnFrame = rememberUpdatedState(onFrame)
  val latestOnFrameFailure = rememberUpdatedState(onFrameFailure)

  DisposableEffect(queue) {
    onDispose { queue.close() }
  }

  LaunchedEffect(queue) {
    while (true) {
      val generation = queue.receiveRequest() ?: break
      withFrameNanos { frameTimeNanos ->
        try {
          latestOnFrame.value(generation, frameTimeNanos)
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          try {
            latestOnFrameFailure.value(failure)
          } catch (reportingFailure: Exception) {
            if (reportingFailure !== failure) failure.addSuppressed(reportingFailure)
          }
        }
      }
    }
  }
}
