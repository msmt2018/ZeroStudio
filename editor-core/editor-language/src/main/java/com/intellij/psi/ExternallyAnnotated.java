package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

/**
 * Maps diagnostics produced for a synthetic or externally supplied element
 * back to a source range in the owning document.
 *
 * <p>A null range means the diagnostic must not be presented for this element.
 * Non-null ranges are interpreted relative to the owning source snapshot and
 * must be validated before publication.</p>
 */
@FunctionalInterface
public interface ExternallyAnnotated {
  TextRange getAnnotationRegion();
}
