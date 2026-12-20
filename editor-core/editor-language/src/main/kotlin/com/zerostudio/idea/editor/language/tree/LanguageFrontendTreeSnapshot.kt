package com.zerostudio.idea.editor.language.tree

import com.zerostudio.idea.editor.language.api.ElementCategory
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.ParserRequest
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSelectionRequest
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSession
import com.zerostudio.idea.editor.language.impl.LanguageFrontendSessionFactory
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the neutral frontend session and its indexed Tree runtime view.
 *
 * The adapter pages direct children from the frontend snapshot. It never asks the frontend to
 * materialize the complete document in one operation, and enforces a hard node budget.
 */
class LanguageFrontendTreeSnapshot private constructor(
  val frontendSession: LanguageFrontendSession,
  val tree: IndexedSyntaxTree,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  val identity get() = frontendSession.requireSnapshot().identity

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    var failure: Throwable? = null
    try {
      tree.close()
    } catch (error: Throwable) {
      failure = error
    }
    try {
      frontendSession.close()
    } catch (error: Throwable) {
      val previous = failure
      if (previous == null) failure = error
      else if (previous !== error) previous.addSuppressed(error)
    }
    failure?.let { throw IllegalStateException("Failed to close language frontend tree snapshot", it) }
  }

  companion object {
    /**
     * Opens one frontend session and builds its Tree view using bounded child pages.
     *
     * [typeIdFor] must return a type registered in [typeRegistry] for every element encountered.
     * Element IDs are preserved verbatim within this snapshot. They are not promoted to stable
     * cross-revision identities.
     */
    suspend fun open(
      factory: LanguageFrontendSessionFactory,
      file: LanguageFile,
      typeRegistry: LanguageElementTypeRegistry,
      typeIdFor: (com.zerostudio.idea.editor.language.api.LanguageElement) -> LanguageElementTypeId,
      request: ParserRequest = ParserRequest(file),
      selection: LanguageFrontendSelectionRequest = LanguageFrontendSelectionRequest(
        languageId = file.language.id.value,
      ),
      maxNodes: Int = DEFAULT_MAX_NODES,
      childPageSize: Int = DEFAULT_CHILD_PAGE_SIZE,
    ): LanguageFrontendTreeSnapshot {
      require(maxNodes > 0)
      require(childPageSize > 0)
      require(typeRegistry.languageId == file.language.id.value)

      val session = factory.open(file, request, selection)
      try {
        val source = session.requireSnapshot()
        check(source.isComplete) {
          "Tree snapshot integration requires a complete frontend structure snapshot"
        }
        val root = source.find(source.rootId)
          ?: throw IllegalStateException("Frontend snapshot root is missing")
        val builder = SyntaxTreeBuilder(
          languageId = source.identity.languageId,
          revision = source.identity.frontendRevision,
          registry = typeRegistry,
          rootId = SyntaxNodeId(root.id.value),
        )
        val visited = HashSet<ElementId>(minOf(maxNodes, 16_384))
        val pending = ArrayDeque<com.zerostudio.idea.editor.language.api.LanguageElement>()
        pending.addLast(root)

        while (pending.isNotEmpty()) {
          request.cancellation.ensureActive()
          val element = pending.removeFirst()
          check(visited.add(element.id)) {
            "Frontend snapshot contains a repeated or cyclic element reference"
          }
          check(visited.size <= maxNodes) {
            "Frontend snapshot exceeds the Tree integration node budget of $maxNodes"
          }
          val typeId = typeIdFor(element)
          val elementType = typeRegistry.require(typeId)
          require((element.category == ElementCategory.ERROR) == elementType.isError) {
            "Parser error element '${element.id.value}' must map to an error element type, and non-error elements must not map to one"
          }
          builder.addNode(
            id = SyntaxNodeId(element.id.value),
            typeId = typeId,
            range = SyntaxByteRange(
              start = element.range.start.byteOffset,
              endExclusive = element.range.end.byteOffset,
            ),
            parentId = element.parentId?.let { SyntaxNodeId(it.value) },
            textHash = 0L,
          )

          var offset = 0L
          while (true) {
            request.cancellation.ensureActive()
            val page = source.children(element.id, offset, childPageSize)
            check(page.parentId == element.id) {
              "Frontend returned a child page for a different parent"
            }
            page.elements.forEach { child ->
              check(child.parentId == element.id) {
                "Frontend returned a child with an inconsistent parent"
              }
              pending.addLast(child)
            }
            val next = page.nextOffset ?: break
            check(next > offset) { "Frontend child pagination did not advance" }
            offset = next
          }
        }
        val tree = builder.build()
        return LanguageFrontendTreeSnapshot(session, tree)
      } catch (error: Throwable) {
        try {
          session.close()
        } catch (closeError: Throwable) {
          if (error !== closeError) error.addSuppressed(closeError)
        }
        throw error
      }
    }

    const val DEFAULT_MAX_NODES = 100_000
    const val DEFAULT_CHILD_PAGE_SIZE = 512
  }
}
