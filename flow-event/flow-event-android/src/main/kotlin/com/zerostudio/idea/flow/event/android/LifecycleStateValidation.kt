package com.zerostudio.idea.flow.event.android

import androidx.lifecycle.Lifecycle

/**
 * Validates the threshold accepted by repeatOnLifecycle and flowWithLifecycle adapters.
 *
 * AndroidX rejects INITIALIZED and DESTROYED as minimum active states. Validate at the public
 * adapter boundary so callers receive a deterministic argument error before launching work.
 */
internal fun Lifecycle.State.requireValidMinActiveState() {
  require(this != Lifecycle.State.INITIALIZED && this != Lifecycle.State.DESTROYED) {
    "minActiveState must be CREATED, STARTED, or RESUMED"
  }
}
