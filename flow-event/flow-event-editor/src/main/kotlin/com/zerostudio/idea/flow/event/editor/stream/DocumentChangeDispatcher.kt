package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch

/** Producer-facing facade that exposes explicit admission/backpressure outcomes. */
public class DocumentChangeDispatcher(
  private val stream: DocumentChangeStream,
) {
  public suspend fun dispatch(batch: DocumentChangeBatch): DocumentStreamPublishResult =
    stream.publish(batch)

  public fun tryDispatch(batch: DocumentChangeBatch): DocumentStreamPublishResult =
    stream.tryPublish(batch)
}
