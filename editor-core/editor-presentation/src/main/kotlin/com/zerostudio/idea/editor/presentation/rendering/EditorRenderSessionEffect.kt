package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import com.zerostudio.idea.editor.api.model.DocumentId

/**
 * Owns one render-session attachment for the lifetime of the keyed Compose host.
 *
 * A document identity change detaches the exact prior session before the new effect is
 * established, while pipeline session fencing prevents stale asynchronous frame preparation
 * from publishing into the replacement. This effect owns only attachment lifetime; it does
 * not create a coroutine scope, prepare frames, observe frame state, or retain host objects.
 *
 * [onSessionChanged] receives the attached session and receives null when that attachment is
 * disposed. Keep the callback lightweight: it runs on the composition effect lifecycle.
 * Consumers needing frame observation should use [rememberEditorRenderFrameState].
 */
@Composable
fun EditorRenderSessionEffect(
  pipeline: EditorRenderFramePipeline,
  documentId: DocumentId,
  onSessionChanged: (EditorRenderSession?) -> Unit,
) {
  val latestOnSessionChanged = rememberUpdatedState(onSessionChanged)

  DisposableEffect(pipeline, documentId) {
    val session = pipeline.attach(documentId)
    latestOnSessionChanged.value(session)

    onDispose {
      pipeline.detach(session)
      latestOnSessionChanged.value(null)
    }
  }
}
