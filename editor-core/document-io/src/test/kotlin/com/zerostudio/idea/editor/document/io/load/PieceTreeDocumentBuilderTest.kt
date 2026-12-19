package com.zerostudio.idea.editor.document.io.load

import org.junit.Assert.assertEquals
import org.junit.Test

class PieceTreeDocumentBuilderTest {
  @Test fun appendsMultipleDecodedChunksIntoOnePieceTree() {
    val builder = PieceTreeDocumentBuilder(Charsets.UTF_8)
    builder.appendDecodedChunk("alpha")
    builder.appendDecodedChunk("\nbeta")
    val storage = builder.build()
    try {
      assertEquals("alpha\nbeta", storage.snapshot().let { snapshot ->
        try { snapshot.getNearestChunk(0, 100) } finally { snapshot.close() }
      })
    } finally {
      storage.close()
    }
  }
}