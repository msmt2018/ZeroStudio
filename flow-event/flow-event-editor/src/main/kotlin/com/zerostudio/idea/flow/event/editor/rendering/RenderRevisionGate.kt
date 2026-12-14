package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import java.util.concurrent.atomic.AtomicReference

public data class RenderRevisionToken(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val generation: RenderGeneration,
)

/** Lock-free gate preventing stale asynchronous layout/render results from committing. */
public class RenderRevisionGate {
  private val latest = AtomicReference<RenderRevisionToken?>(null)

  public fun advance(token: RenderRevisionToken): Boolean {
    while (true) {
      val current = latest.get()
      if (current != null && token.generation <= current.generation) return false
      if (current != null) {
        val sameOwner =
          token.documentId == current.documentId &&
            token.editorInstanceId == current.editorInstanceId
        if (sameOwner && token.documentRevision < current.documentRevision) return false
        if (sameOwner && token.layoutRevision < current.layoutRevision) return false
      }
      if (latest.compareAndSet(current, token)) return true
    }
  }

  public fun accepts(token: RenderRevisionToken): Boolean = latest.get() == token

  public fun current(): RenderRevisionToken? = latest.get()
}
