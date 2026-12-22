package com.intellij.openapi.project;

/**
 * Minimal project identity and lifecycle contract consumed by the PSI
 * compatibility surface. This is a ZeroStudio-owned interface, not the
 * IntelliJ project/service container.
 *
 * <p>Services and extensions are resolved through explicit ZeroStudio runtime
 * registries, never through reflective service lookup on this object.</p>
 */
public interface Project {
  String getProjectId();

  boolean isDisposed();
}
