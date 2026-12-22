package com.intellij.openapi.editor;

import com.zerostudio.idea.editor.api.document.EditorDocument;
import com.zerostudio.idea.editor.api.document.DocumentSnapshot;

/**
 * Read-only compatibility adapter over the authoritative ZeroStudio
 * EditorDocument. Text ownership and mutation remain in editor-api/document
 * engine; this interface does not introduce a second text buffer.
 *
 * <p>Scalar identity/version values are exposed in Java-friendly primitive
 * form because the Kotlin editor API models them as inline value classes.</p>
 */
public interface Document {
  EditorDocument getEditorDocument();

  String getDocumentId();

  long getModificationStamp();

  default DocumentSnapshot createSnapshot() {
    return getEditorDocument().snapshot();
  }
}
