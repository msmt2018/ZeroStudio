package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities
import org.junit.Assert.fail
import org.junit.Test

class OutputCommitCapabilityPolicyTest {
  @Test fun strictAtomicRejectsUnknown() {
    try {
      OutputCommitCapabilityPolicy.validate(
        DocumentProviderCapabilities(
          write = CapabilitySupport.SUPPORTED,
          atomicReplace = CapabilitySupport.UNKNOWN,
        ),
        OutputCommitCapabilityPolicy.Mode.STRICT_ATOMIC,
      )
      fail("Expected atomic replacement rejection")
    } catch (_: DocumentIoFailure.AtomicReplaceUnavailable) {
      Unit
    }
  }

  @Test fun explicitNonAtomicAllowsUnsupportedAtomicity() {
    OutputCommitCapabilityPolicy.validate(
      DocumentProviderCapabilities(
        write = CapabilitySupport.SUPPORTED,
        atomicReplace = CapabilitySupport.UNSUPPORTED,
      ),
      OutputCommitCapabilityPolicy.Mode.EXPLICIT_NON_ATOMIC,
    )
  }
}