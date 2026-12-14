package com.zerostudio.idea.flow.event.editor.projection

import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.editor.api.EditorEventPublisher
import com.zerostudio.idea.flow.event.editor.api.EditorInteractionTopics
import com.zerostudio.idea.flow.event.editor.interaction.EditorInteractionEvent
import com.zerostudio.idea.flow.event.editor.lifecycle.EditorInstanceEventScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Job as CoroutineJob

/** Owns only collector jobs; the EditorSession remains the authoritative state owner. */
public class EditorSessionProjectionHandle internal constructor(
  private val supervisor: SupervisorJob,
  public val jobs: List<Job>,
) : AutoCloseable {
  override fun close() {
    supervisor.cancel()
  }
}

public class EditorSessionStateProjection(
  private val source: EditorSessionStateSource,
  private val publisher: EditorEventPublisher,
) {
  public fun attach(ownerScope: CoroutineScope): EditorSessionProjectionHandle {
    val supervisor = SupervisorJob(ownerScope.coroutineContext[CoroutineJob])
    val scope = CoroutineScope(ownerScope.coroutineContext + supervisor)
    val jobs = listOf(
      scope.launch {
        source.cursorSet.filterNotNull().collect { event -> publish(event) }
      },
      scope.launch {
        source.selectionState.filterNotNull().collect { event -> publish(event) }
      },
      scope.launch {
        source.viewport.filterNotNull().collect { event -> publish(event) }
      },
    )
    return EditorSessionProjectionHandle(supervisor, jobs)
  }

  private suspend fun publish(event: EditorInteractionEvent) {
    val identity = when (event) {
      is com.zerostudio.idea.flow.event.editor.interaction.CursorSetChanged ->
        event.documentId to event.editorInstanceId
      is com.zerostudio.idea.flow.event.editor.interaction.SelectionSetChanged ->
        event.documentId to event.editorInstanceId
      is com.zerostudio.idea.flow.event.editor.interaction.SelectionCleared ->
        event.documentId to event.editorInstanceId
      is com.zerostudio.idea.flow.event.editor.interaction.ViewportChanged ->
        event.documentId to event.editorInstanceId
      else -> error("EditorSessionStateSource emitted a non-state interaction event")
    }
    require(identity.first == source.documentId && identity.second == source.editorInstanceId) {
      "EditorSession state projection crossed its document/instance scope"
    }
    val viewRevision = when (event) {
      is com.zerostudio.idea.flow.event.editor.interaction.CursorSetChanged -> event.viewRevision
      is com.zerostudio.idea.flow.event.editor.interaction.SelectionSetChanged -> event.viewRevision
      is com.zerostudio.idea.flow.event.editor.interaction.SelectionCleared -> event.viewRevision
      is com.zerostudio.idea.flow.event.editor.interaction.ViewportChanged -> event.viewRevision
      else -> error("Unsupported EditorSession state event")
    }
    publisher.publish(
      topic = EditorInteractionTopics.events,
      event = event,
      scopeId = EditorInstanceEventScope.forEditorInstance(source.editorInstanceId),
      correlationId = CorrelationId(
        source.editorInstanceId.value + ":" + viewRevision.value.toString(),
      ),
    )
  }
}
