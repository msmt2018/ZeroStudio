package com.zerostudio.idea.flow.event.core.api

/**
 * Marker for immutable event payloads.
 *
 * Events must not retain Android UI objects, mutable document buffers, credentials, or other
 * lifecycle-bound resources. Payloads should contain stable identifiers and immutable values.
 */
public interface Event
