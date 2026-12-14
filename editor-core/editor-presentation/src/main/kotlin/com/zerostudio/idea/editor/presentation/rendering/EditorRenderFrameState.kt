package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/**
 * Exposes the pipeline's latest immutable frame as Compose-observable state.
 *
 * This adapter is intentionally state-only: it does not schedule frames, prepare layouts,
 * read document data, or own an editor session. The caller must attach the session and run
 * frame preparation through [EditorRenderFramePipeline]. A session switch creates a new
 * subscription; disposing the composition closes the previous subscription.
 *
 * Store notifications can originate on a worker thread. The holder serializes state updates
 * and accepts only strictly newer store revisions, so a delayed callback or the initial
 * snapshot cannot overwrite a newer frame. The store's atomic observe operation closes the
 * registration/read race without polling.
 */
@Composable
fun rememberEditorRenderFrameState(
  pipeline: EditorRenderFramePipeline,
  session: EditorRenderSession,
): State<EditorRenderFrameStore.Snapshot> {
  val holder = remember(pipeline, session) {
    EditorRenderFrameStateHolder(pipeline.stateSnapshot(session))
  }

  DisposableEffect(pipeline, session, holder) {
    val observation = pipeline.observe(session, holder::update)
    // The initial snapshot is captured atomically with observer registration. Revision
    // fencing also handles a publication callback that raced this initialization.
    holder.update(observation.initialSnapshot)
    onDispose {
      observation.close()
    }
  }

  return holder.state
}

private class EditorRenderFrameStateHolder(
  initialSnapshot: EditorRenderFrameStore.Snapshot,
) {
  private val lock = Any()
  private val mutableState = mutableStateOf(initialSnapshot)

  val state: State<EditorRenderFrameStore.Snapshot>
    get() = mutableState

  fun update(snapshot: EditorRenderFrameStore.Snapshot) {
    synchronized(lock) {
      if (snapshot.revision > mutableState.value.revision) {
        mutableState.value = snapshot
      }
    }
  }
}
