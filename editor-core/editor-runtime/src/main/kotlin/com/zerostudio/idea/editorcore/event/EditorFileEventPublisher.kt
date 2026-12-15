package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult

/**
 * Publishes file-system facts into the existing editor-domain topic.
 *
 * Callers must invoke this adapter only after a storage provider, workspace watcher or file
 * operation has produced an authoritative outcome. This class does not observe the file system,
 * infer changes from UI requests, or create a second event bus.
 *
 * Workspace and file scopes are intentionally separate: workspace consumers receive the resource
 * tree's events, while file consumers receive only events explicitly routed to that opaque file ID.
 * The returned DeliveryResult describes admission to Flow Event, not completion by subscribers.
 */
class EditorFileEventPublisher(
  private val hub: EditorEventHub,
) {
  /** Suspends according to the configured Flow Event backpressure policy. */
  suspend fun publishWorkspaceEvent(
    workspaceId: String,
    event: EditorFileEvent,
  ): DeliveryResult = hub.publish(event, EditorEventScopes.workspace(workspaceId))

  /** Non-blocking workspace publication; callers must handle every non-Accepted result. */
  fun tryPublishWorkspaceEvent(
    workspaceId: String,
    event: EditorFileEvent,
  ): DeliveryResult = hub.tryPublish(event, EditorEventScopes.workspace(workspaceId))

  /** Suspends according to the configured Flow Event backpressure policy. */
  suspend fun publishFileEvent(
    fileId: String,
    event: EditorFileEvent,
  ): DeliveryResult = hub.publish(event, EditorEventScopes.file(fileId))

  /** Non-blocking file publication; callers must handle every non-Accepted result. */
  fun tryPublishFileEvent(
    fileId: String,
    event: EditorFileEvent,
  ): DeliveryResult = hub.tryPublish(event, EditorEventScopes.file(fileId))
}
