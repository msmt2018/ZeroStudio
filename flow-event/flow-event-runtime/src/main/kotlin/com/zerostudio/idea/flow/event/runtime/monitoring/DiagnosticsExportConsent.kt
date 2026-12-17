package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Explicit opt-in boundary for exporting runtime diagnostics.
 *
 * Implementations must serialize [setGranted] with [withGrantedConsent]. When revocation returns,
 * no export that began under the previous grant may still be writing to its sink.
 */
public interface DiagnosticsExportConsent {
  public fun isGranted(): Boolean

  public suspend fun setGranted(granted: Boolean)

  public suspend fun <T> withGrantedConsent(block: suspend () -> T): T?
}
