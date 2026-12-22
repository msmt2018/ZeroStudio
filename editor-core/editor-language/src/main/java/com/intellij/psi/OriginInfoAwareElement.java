package com.intellij.psi;

/**
 * Optional origin metadata for a structural element.
 *
 * <p>The value is descriptive metadata only. It must not be used as a file
 * identity or as a substitute for the element's versioned source range.</p>
 */
public interface OriginInfoAwareElement {
  String getOriginInfo();
}
