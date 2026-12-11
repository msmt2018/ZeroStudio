package com.zerostudio.idea.flow.event.core

/**
 * Marker contract for immutable, application-level events.
 *
 * Event payloads should contain stable identifiers and immutable values only.
 * Android objects, credentials, mutable document snapshots, and lifecycle-bound
 * references must not be carried by generic events.
 */
interface Event
