package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.lifecycle.EditorDocumentLifecycleEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

public fun interface EditorDocumentLifecycleSource {
  public fun events(): Flow<EditorDocumentLifecycleEvent>
}

/** Publishes authoritative, low-frequency lifecycle facts without maintaining a second state store. */
public class EditorDocumentLifecycleEventAdapter(
  private val source: EditorDocumentLifecycleSource,
  private val publisher: EditorEventPublisher,
) {
  public fun start(ownerScope: CoroutineScope): Job =
    ownerScope.launch {
      source.events().collect { event ->
        publisher.publish(
          topic = EditorDocumentLifecycleTopics.events,
          event = event,
          scopeId = DocumentEventScope.forDocument(event.documentId),
        )
      }
    }
}
