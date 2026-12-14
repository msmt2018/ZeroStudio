package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import java.util.Collections

public class RenderInvalidation(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val generation: RenderGeneration,
  ranges: List<TextByteRange>,
  public val fullInvalidation: Boolean = false,
) : EditorVisualEvent {
  public val ranges: List<TextByteRange> =
    Collections.unmodifiableList(ArrayList(ranges))

  init {
    require(fullInvalidation || this.ranges.isNotEmpty()) {
      "A partial render invalidation must include at least one range"
    }
    require(!fullInvalidation || this.ranges.isEmpty()) {
      "A full render invalidation must not carry partial ranges"
    }
    for (index in 1 until this.ranges.size) {
      require(this.ranges[index - 1].endExclusive <= this.ranges[index].start) {
        "Render invalidation ranges must be sorted and non-overlapping"
      }
    }
  }

  public fun asFullInvalidation(nextGeneration: RenderGeneration = generation): RenderInvalidation =
    RenderInvalidation(
      documentId = documentId,
      editorInstanceId = editorInstanceId,
      documentRevision = documentRevision,
      layoutRevision = layoutRevision,
      generation = nextGeneration,
      ranges = emptyList(),
      fullInvalidation = true,
    )
}

public data class RenderCommitted(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val generation: RenderGeneration,
  public val frameId: String,
) : EditorVisualEvent {
  init { require(frameId.isNotBlank()) }
}

public enum class RenderFailureCode {
  SNAPSHOT_UNAVAILABLE,
  LAYOUT_UNAVAILABLE,
  RESOURCE_EXHAUSTED,
  SURFACE_LOST,
  INTERNAL,
}

public data class RenderFailed(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val generation: RenderGeneration,
  public val failureCode: RenderFailureCode,
) : EditorVisualEvent

public data class RenderCancelled(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val generation: RenderGeneration,
) : EditorVisualEvent
