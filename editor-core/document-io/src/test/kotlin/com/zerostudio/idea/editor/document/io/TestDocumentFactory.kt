package com.zerostudio.idea.editor.document.io

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument

internal object TestDocumentFactory {
  fun create(
    id: String = "test-document",
    text: String = "",
    metadata: DocumentMetadata = DocumentMetadata(),
  ): EditorDocument {
    val builder = PieceTreeDocumentBuffer.Companion.Builder(Charsets.UTF_8)
    builder.appendChunk(text)
    return PieceTreeEditorDocument(
      id = DocumentId(id),
      storage = builder.build(),
      metadata = metadata,
      saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
    )
  }
}