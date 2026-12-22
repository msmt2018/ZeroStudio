package com.intellij.lang;

/**
 * Read-only parser input identity exposed to diagnostics. Implementations are
 * tied to one immutable document snapshot and must not expose mutable document
 * text storage.
 */
public interface PsiBuilder {
  String getDocumentId();

  long getDocumentVersion();

  long getSourceByteLength();
}
