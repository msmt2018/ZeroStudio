// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.psi;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Android-compatible reference service boundary.
 *
 * The IntelliJ Application service container is intentionally not referenced here.
 * The Android host installs the implementation during editor-language initialization.
 */
public abstract class PsiReferenceService {
  private static final AtomicReference<PsiReferenceService> SERVICE = new AtomicReference<>();

  /**
   * Returns the process-wide service installed by the Android host.
   *
   * @throws IllegalStateException if the host has not installed a service
   */
  public static @NotNull PsiReferenceService getService() {
    PsiReferenceService service = SERVICE.get();
    if (service == null) {
      throw new IllegalStateException("PsiReferenceService has not been installed");
    }
    return service;
  }

  /**
   * Installs the service exactly once. Replacing a live service is prohibited because
   * PSI clients may retain references to the previous implementation.
   */
  public static void installService(@NotNull PsiReferenceService service) {
    Objects.requireNonNull(service, "service");
    if (!SERVICE.compareAndSet(null, service)) {
      throw new IllegalStateException("PsiReferenceService is already installed");
    }
  }

  /**
   * Removes the currently installed service only when the caller supplies the same instance.
   * This supports deterministic host shutdown without removing a replacement service.
   */
  public static boolean uninstallService(@NotNull PsiReferenceService service) {
    Objects.requireNonNull(service, "service");
    return SERVICE.compareAndSet(service, null);
  }

  /**
   * Returns element references and, for contributed hosts, references supplied by
   * the registered Android reference-provider implementation.
   */
  public abstract @NotNull List<PsiReference> getReferences(
      @NotNull PsiElement element,
      @NotNull Hints hints
  );

  public PsiReference @NotNull [] getContributedReferences(@NotNull PsiElement element) {
    List<PsiReference> references = getReferences(element, Hints.NO_HINTS);
    return references.toArray(PsiReference.EMPTY_ARRAY);
  }

  /** Hints used to filter reference-provider work before expensive matching. */
  public static class Hints {
    public static final Hints NO_HINTS = new Hints();
    public static final Hints HIGHLIGHTED_REFERENCES = new Hints();

    public final @Nullable PsiElement target;
    public final @Nullable Integer offsetInElement;

    public Hints() {
      this(null, null);
    }

    public Hints(@Nullable PsiElement target, @Nullable Integer offsetInElement) {
      this.target = target;
      this.offsetInElement = offsetInElement;
    }
  }
}
