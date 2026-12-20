package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata

class DocumentOutputCommitter {
  suspend fun commit(handle: DocumentOutputHandle): DocumentResourceMetadata {
    handle.prepare()
    return handle.commit()
  }

  suspend fun abortQuietly(handle: DocumentOutputHandle) {
    runCatching { handle.abort() }
  }
}