package com.zerostudio.idea.flow.event.core.api

/**
 * Marker contract for immutable event payload snapshots.
 *
 * Implementations should contain stable identifiers and immutable values only. They must not
 * retain Android/UI objects, mutable document buffers, mutable collections exposed to callers,
 * credentials, tokens, file handles, or resources whose lifetime is shorter than the event.
 *
 * Core deliberately performs no reflection or deep-copying: immutability is an event-type
 * responsibility and cannot be inferred safely at runtime.
 */
public interface Event
