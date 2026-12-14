package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.SubscriptionId

/** Registration identity and last acknowledged cursor for one stream collector. */
public class DocumentConsumerRegistration internal constructor(
  public val subscriptionId: SubscriptionId,
  @Volatile public var cursor: DocumentConsumerCursor,
)
