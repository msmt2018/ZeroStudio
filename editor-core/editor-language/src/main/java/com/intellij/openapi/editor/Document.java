package com.intellij.openapi.editor;

import com.zerostudio.idea.editor.api.document.EditorDocument;
import com.zerostudio.idea.editor.api.document.DocumentSnapshot;
import com.zerostudio.idea.editor.api.model.DocumentId;
import com.zerostudio.idea.editor.api.model.DocumentVersion;

/**
 * Read-only compatibility adapter over the authoritative ZeroStudio
 * EditorDocument. Text ownership and mutation remain in editor-api/document
 * engine; this interface does not introduce a second text buffer.
 */
public interface Document {
  EditorDocument getEditorDocument();

  default DocumentId getDocumentId() {
    return getEditorDocument().getId();
  }

  default DocumentVersion getVersion() {
    return getEditorDocument().getVersion();
  }

  default long getModificationStamp() {
    return getVersion().getValue();
  }

  default DocumentSnapshot createSnapshot() {
    return getEditorDocument().snapshot();
  }
}
