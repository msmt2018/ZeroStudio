package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import java.util.concurrent.atomic.AtomicReference

public data class RenderRevisionToken(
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
      if (current != null && token.documentRevision < current.documentRevision) return false
      if (latest.compareAndSet(current, token)) return true
    }
  }

  public fun accepts(token: RenderRevisionToken): Boolean = latest.get() == token

  public fun current(): RenderRevisionToken? = latest.get()
}
