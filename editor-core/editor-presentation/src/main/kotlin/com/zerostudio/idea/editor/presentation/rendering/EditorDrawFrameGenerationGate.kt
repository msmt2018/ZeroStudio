package com.zerostudio.idea.editor.presentation.rendering

/**
 * Rejects duplicate or out-of-order draw frames at the presentation boundary.
 *
 * A producer must assign [EditorDrawFrame.generation] monotonically within one
 * attached editor session. The gate intentionally does not compare document
 * versions: version ordering belongs to the document model, while this value
 * orders frame publication (including layout/configuration-only changes).
 *
 * Call [reset] when the owning editor session is detached or replaced.
 * This class retains no frame, document snapshot, text payload, or Compose state.
 */
class EditorDrawFrameGenerationGate {
  private var lastAcceptedGeneration: Long? = null

  /**
   * Returns true only when [frame] has a generation newer than the last
   * accepted frame. The first frame after construction/reset is accepted.
   */
  @Synchronized
  fun accept(frame: EditorDrawFrame): Boolean {
    val generation = frame.generation
    val previous = lastAcceptedGeneration
    if (previous != null && generation <= previous) return false
    lastAcceptedGeneration = generation
    return true
  }

  /** Clears publication ordering for a newly attached/replaced editor session. */
  @Synchronized
  fun reset() {
    lastAcceptedGeneration = null
  }

  @Synchronized
  fun lastAcceptedGeneration(): Long? = lastAcceptedGeneration
}
