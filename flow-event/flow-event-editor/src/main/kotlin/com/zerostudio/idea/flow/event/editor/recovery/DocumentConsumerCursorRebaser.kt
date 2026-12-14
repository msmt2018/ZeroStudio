package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState

/** Repositions a live stream registration to the exact snapshot cursor before consumer resume. */
public fun interface DocumentConsumerCursorRebaser {
  public suspend fun rebase(state: ConsumerRevisionState)
}
