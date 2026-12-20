package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PieceTreeDocumentBuilderTest {
  @Test
  fun appendsMultipleDecodedChunksIntoOnePieceTree() = runBlocking {
    val builder = PieceTreeDocumentBuilder(Charsets.UTF_8)
    builder.appendDecodedChunk("alpha")
    builder.appendDecodedChunk("\nbeta")
    val storage = builder.build()
    val snapshot = storage.createEditorSnapshot(DocumentId("builder-test"))
    try {
      assertEquals(
        "alpha\nbeta",
        snapshot.read(TextRange(TextOffset(0), TextOffset(snapshot.byteLength))).text,
      )
    } finally {
      snapshot.close()
      storage.close()
    }
  }
}
