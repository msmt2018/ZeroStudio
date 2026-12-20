package com.zerostudio.idea.editor.language.core

import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementPage
import com.zerostudio.idea.editor.language.api.ElementPredicate
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.TraversalOrder
import com.zerostudio.idea.editor.language.api.ElementTraversalRequest
import com.zerostudio.idea.editor.language.api.LanguageElementVisitor
import java.util.ArrayDeque
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable, indexed structure snapshot for small/medium materialized syntax regions.
 *
 * The constructor validates all relationships once. Frontends handling very large documents
 * should implement LanguageStructureSnapshot directly and page children from their native or
 * external index rather than constructing this fully materialized implementation.
 */
class IndexedLanguageStructureSnapshot(
  override val identity: com.zerostudio.idea.editor.language.api.LanguageFileIdentity,
  override val rootId: ElementId,
  elements: Collection<LanguageElement>,
  override val isComplete: Boolean,
) : LanguageStructureSnapshot {
  private val closed = AtomicBoolean(false)
  private val byId: Map<ElementId, LanguageElement>

  init {
    val index = LinkedHashMap<ElementId, LanguageElement>(elements.size)
    elements.forEach { element ->
      require(index.put(element.id, element) == null) {
        "Duplicate language element ID: ${element.id.value}"
      }
    }
    require(rootId in index) { "Root element is not present in the snapshot" }
    val root = index.getValue(rootId)
    require(root.parentId == null) { "Root element must not have a parent" }

    val childMembership = HashMap<ElementId, Set<ElementId>>(index.size)
    index.values.forEach { parent ->
      childMembership[parent.id] = parent.childIds.toHashSet()
      parent.childIds.forEach { childId ->
        val child = index[childId]
          ?: throw IllegalArgumentException(
            "Element '${parent.id.value}' references missing child '${childId.value}'",
          )
        require(child.parentId == parent.id) {
          "Child '${childId.value}' has an inconsistent parent reference"
        }
        require(child.range.start.byteOffset >= parent.range.start.byteOffset)
        require(child.range.end.byteOffset <= parent.range.end.byteOffset)
      }
    }

    index.values.forEach { element ->
      element.parentId?.let { parentId ->
        val parent = index[parentId]
          ?: throw IllegalArgumentException(
            "Element '${element.id.value}' references missing parent '${parentId.value}'",
          )
        require(element.id in childMembership.getValue(parentId)) {
          "Parent '${parentId.value}' does not list child '${element.id.value}'",
        }
      }
    }

    validateAcyclic(index)
    byId = Collections.unmodifiableMap(index)
  }

  override fun find(id: ElementId): LanguageElement? {
    ensureOpen()
    return byId[id]
  }

  override fun children(parentId: ElementId, offset: Long, limit: Int): ElementPage {
    ensureOpen()
    require(offset >= 0L)
    require(limit > 0)
    val parent = byId[parentId]
      ?: throw NoSuchElementException("Unknown parent element '${parentId.value}'")
    val start = offset.coerceAtMost(parent.childIds.size.toLong()).toInt()
    val end = minOf(parent.childIds.size.toLong(), start.toLong() + limit.toLong()).toInt()
    val page = ArrayList<LanguageElement>(end - start)
    for (index in start until end) {
      val childId = parent.childIds[index]
      page += byId.getValue(childId)
    }
    val next = if (end < parent.childIds.size) end.toLong() else null
    return ElementPage(
      parentId = parentId,
      offset = start.toLong(),
      elements = Collections.unmodifiableList(page),
      nextOffset = next,
      isComplete = next == null,
    )
  }

  /**
   * Traverses from [request.startId] without recursion.
   *
   * The visitor is invoked for no more than maxElements. Returning false stops immediately.
   * Cancellation is checked before each element and before each child expansion.
   */
  fun traverse(
    request: ElementTraversalRequest,
    visitor: LanguageElementVisitor,
  ): TraversalSummary {
    ensureOpen()
    val start = byId[request.startId]
      ?: throw NoSuchElementException("Unknown traversal start '${request.startId.value}'")
    val visited = HashSet<ElementId>(minOf(request.maxElements, 16_384))
    var count = 0
    var stoppedByVisitor = false
    var truncated = false

    when (request.order) {
      TraversalOrder.PRE_ORDER -> {
        val stack = ArrayDeque<Pair<ElementId, Int>>()
        stack.addLast(start.id to 0)
        while (stack.isNotEmpty()) {
          request.cancellation.ensureActive()
          if (count >= request.maxElements) {
            truncated = true
            break
          }
          val (id, depth) = stack.removeLast()
          if (!visited.add(id)) continue
          val element = byId.getValue(id)
          count++
          if (!visitor.visit(element, depth)) {
            stoppedByVisitor = true
            break
          }
          if (depth >= request.maxDepth && element.childIds.isNotEmpty()) {
            truncated = true
            continue
          }
          val available = (request.maxElements - count - stack.size).coerceAtLeast(0)
          val childCount = minOf(element.childIds.size, available)
          if (childCount < element.childIds.size) truncated = true
          for (index in childCount - 1 downTo 0) {
            request.cancellation.ensureActive()
            stack.addLast(element.childIds[index] to depth + 1)
          }
        }
      }

      TraversalOrder.POST_ORDER -> {
        val stack = ArrayDeque<TraversalFrame>()
        stack.addLast(TraversalFrame(start.id, 0, false))
        while (stack.isNotEmpty()) {
          request.cancellation.ensureActive()
          val frame = stack.removeLast()
          val element = byId.getValue(frame.id)
          if (frame.expanded) {
            if (!visited.add(frame.id)) continue
            if (count >= request.maxElements) {
              truncated = true
              break
            }
            count++
            if (!visitor.visit(element, frame.depth)) {
              stoppedByVisitor = true
              break
            }
          } else {
            if (frame.depth >= request.maxDepth && element.childIds.isNotEmpty()) {
              truncated = true
              stack.addLast(TraversalFrame(frame.id, frame.depth, true))
              continue
            }
            stack.addLast(TraversalFrame(frame.id, frame.depth, true))
            val available = (request.maxElements - count - stack.size).coerceAtLeast(0)
            val candidates = ArrayList<ElementId>(minOf(available, 256))
            for (childId in element.childIds) {
              request.cancellation.ensureActive()
              if (childId in visited) continue
              if (candidates.size >= available) {
                truncated = true
                break
              }
              candidates += childId
            }
            candidates.asReversed().forEach { childId ->
              request.cancellation.ensureActive()
              stack.addLast(TraversalFrame(childId, frame.depth + 1, false))
            }
          }
        }
      }

      TraversalOrder.BREADTH_FIRST -> {
        val queue = ArrayDeque<Pair<ElementId, Int>>()
        queue.addLast(start.id to 0)
        while (queue.isNotEmpty()) {
          request.cancellation.ensureActive()
          if (count >= request.maxElements) {
            truncated = true
            break
          }
          val (id, depth) = queue.removeFirst()
          if (!visited.add(id)) continue
          val element = byId.getValue(id)
          count++
          if (!visitor.visit(element, depth)) {
            stoppedByVisitor = true
            break
          }
          if (depth >= request.maxDepth && element.childIds.isNotEmpty()) {
            truncated = true
            continue
          }
          val available = (request.maxElements - count - queue.size).coerceAtLeast(0)
          val childCount = minOf(element.childIds.size, available)
          if (childCount < element.childIds.size) truncated = true
          for (index in 0 until childCount) {
            request.cancellation.ensureActive()
            queue.addLast(element.childIds[index] to depth + 1)
          }
        }
      }
    }

    return TraversalSummary(
      visitedElements = count,
      isTruncated = truncated,
      stoppedByVisitor = stoppedByVisitor,
    )
  }

  fun query(
    startId: ElementId,
    predicate: ElementPredicate,
    maxResults: Int,
    maxVisited: Int,
    maxDepth: Int,
    cancellation: com.zerostudio.idea.editor.language.core.api.CancellationProbe =
      com.zerostudio.idea.editor.language.core.api.NeverCancelled,
  ): ElementQueryResult {
    require(maxResults > 0)
    val matches = ArrayList<LanguageElement>(minOf(maxResults, 256))
    val summary = traverse(
      ElementTraversalRequest(
        startId = startId,
        order = TraversalOrder.PRE_ORDER,
        maxElements = maxVisited,
        maxDepth = maxDepth,
        cancellation = cancellation,
      ),
    ) { element, _ ->
      if (predicate.matches(element)) {
        matches += element
      }
      matches.size < maxResults
    }
    val hitResultLimit = matches.size >= maxResults
    return ElementQueryResult(
      elements = Collections.unmodifiableList(matches),
      visitedElements = summary.visitedElements,
      isTruncated = summary.isTruncated || hitResultLimit,
    )
  }

  override fun close() {
    closed.set(true)
  }

  private fun ensureOpen() {
    check(!closed.get()) { "Language structure snapshot is closed" }
  }

  private fun validateAcyclic(index: Map<ElementId, LanguageElement>) {
    val colors = HashMap<ElementId, Byte>(index.size)
    index.keys.forEach { start ->
      if (colors[start] == 2.toByte()) return@forEach
      val stack = ArrayDeque<Pair<ElementId, Boolean>>()
      stack.addLast(start to false)
      while (stack.isNotEmpty()) {
        val (id, exiting) = stack.removeLast()
        if (exiting) {
          colors[id] = 2
          continue
        }
        when (colors[id]) {
          1.toByte() -> throw IllegalArgumentException("Cycle detected in language element tree")
          2.toByte() -> continue
        }
        colors[id] = 1
        stack.addLast(id to true)
        index.getValue(id).childIds.asReversed().forEach { childId ->
          if (colors[childId] == 1.toByte()) {
            throw IllegalArgumentException("Cycle detected in language element tree")
          }
          if (colors[childId] != 2.toByte()) stack.addLast(childId to false)
        }
      }
    }
  }

  private data class TraversalFrame(
    val id: ElementId,
    val depth: Int,
    val expanded: Boolean,
  )
}

/** Bounded traversal result. */
data class TraversalSummary(
  val visitedElements: Int,
  val isTruncated: Boolean,
  val stoppedByVisitor: Boolean,
)

/** Bounded query result. */
data class ElementQueryResult(
  val elements: List<LanguageElement>,
  val visitedElements: Int,
  val isTruncated: Boolean,
)
