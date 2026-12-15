package com.zerostudio.idea.flow.event.android.callback

/** Signals that a platform callback outpaced its bounded Flow buffer. */
public class CallbackBufferOverflowException(
  public val capacity: Int,
) : IllegalStateException("Platform callback exceeded the Flow buffer capacity of $capacity")
