package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities

/** Atomicity is a caller-visible guarantee; UNKNOWN is never silently downgraded. */
object OutputCommitCapabilityPolicy {
  enum class Mode { STRICT_ATOMIC, EXPLICIT_NON_ATOMIC }

  fun validate(capabilities: DocumentProviderCapabilities, mode: Mode) {
    when (capabilities.atomicReplace) {
      CapabilitySupport.SUPPORTED -> Unit
      CapabilitySupport.UNSUPPORTED -> if (mode == Mode.STRICT_ATOMIC) {
        throw DocumentIoFailure.AtomicReplaceUnavailable("Provider does not support atomic replacement")
      }
      CapabilitySupport.UNKNOWN -> if (mode == Mode.STRICT_ATOMIC) {
        throw DocumentIoFailure.AtomicReplaceUnavailable("Provider atomic replacement capability is unknown")
      }
    }
    if (capabilities.write == CapabilitySupport.UNSUPPORTED ||
      (capabilities.write == CapabilitySupport.UNKNOWN && mode == Mode.STRICT_ATOMIC)) {
      throw DocumentIoFailure.ReadOnlyResource("Provider write capability is unavailable or unknown")
    }
  }
}
