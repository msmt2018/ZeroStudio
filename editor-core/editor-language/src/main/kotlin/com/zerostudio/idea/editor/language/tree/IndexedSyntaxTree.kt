package com.zerostudio.idea.editor.language.tree

import kotlinx.coroutines.CancellationException
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicReference

@JvmInline
value class SyntaxNodeId(val value: String) {
  init { require(value.isNotBlank()) }
}

data class SyntaxByteRange(val start: Long, val endExclusive: Long) {
  init { require(start >= 0L); require(endExclusive >= start) }
  val length: Long get() = endExclusive - start
  fun contains(other: SyntaxByteRange): Boolean =
    other.start >= start && other.endExclusive <= endExclusive
}

class SyntaxNodeRecord(
  val id: SyntaxNodeId,
  val typeId: LanguageElementTypeId,
  val range: SyntaxByteRange,
  val parentId: SyntaxNodeId?,
  childIds: List<SyntaxNodeId>,
  val textHash: Long,
) {
  val childIds: List<SyntaxNodeId> = Collections.unmodifiableList(childIds.toList())
  init {
    require(this.childIds.distinct().size == this.childIds.size)
    require(id !in this.childIds)
  }
}

data class SyntaxNodePage(
  val parentId: SyntaxNodeId,
  val offset: Int,
  val nodes: List<SyntaxNodeRecord>,
  val nextOffset: Int?,
) {
  init {
    require(offset >= 0)
    require(nodes.isNotEmpty() || nextOffset == null)
    require(nextOffset == null || nextOffset > offset)
  }
}

/** Immutable indexed tree with validated ownership, range containment and cycle freedom. */
class IndexedSyntaxTree(
  val languageId: String,
  val revision: String,
  val rootId: SyntaxNodeId,
  records: Collection<SyntaxNodeRecord>,
  private val typeRegistry: LanguageElementTypeRegistry? = null,
) {
  private val nodes: Map<SyntaxNodeId, SyntaxNodeRecord>
  private val closed = AtomicReference(false)

  init {
    require(languageId.isNotBlank())
    require(revision.isNotBlank())
    val index = LinkedHashMap<SyntaxNodeId, SyntaxNodeRecord>(records.size)
    records.forEach { record ->
      require(index.put(record.id, record) == null) { "Duplicate syntax node ID: " + record.id.value }
    }
    typeRegistry?.let { registry ->
      require(registry.languageId == languageId) { "Syntax tree language does not match element type registry" }
      index.values.forEach { node -> registry.require(node.typeId) }
    }
    val root = index[rootId] ?: throw IllegalArgumentException("Syntax tree root is missing")
    require(root.parentId == null)
    require(index.values.count { it.parentId == null } == 1) {
      "A syntax tree must contain exactly one root node"
    }
    index.values.forEach { parent ->
      parent.childIds.forEach { childId ->
        val child = index[childId] ?: throw IllegalArgumentException("Missing child node: " + childId.value)
        require(child.parentId == parent.id)
        require(parent.range.contains(child.range))
      }
    }
    index.values.forEach { node ->
      node.parentId?.let { parentId ->
        val parent = index[parentId] ?: throw IllegalArgumentException("Missing parent node: " + parentId.value)
        require(node.id in parent.childIds) { "Parent does not list child: " + node.id.value }
      }
    }
    validateAcyclic(index)
    nodes = Collections.unmodifiableMap(index)
  }

  val size: Int get() { ensureOpen(); return nodes.size }

  fun find(id: SyntaxNodeId): SyntaxNodeRecord? {
    ensureOpen()
    return nodes[id]
  }

  fun allNodes(): List<SyntaxNodeRecord> {
    ensureOpen()
    return Collections.unmodifiableList(nodes.values.toList())
  }

  fun require(id: SyntaxNodeId): SyntaxNodeRecord =
    find(id) ?: throw NoSuchElementException("Unknown syntax node: " + id.value)

  fun children(parentId: SyntaxNodeId, offset: Int = 0, limit: Int): SyntaxNodePage {
    ensureOpen()
    require(offset >= 0)
    require(limit > 0)
    val parent = require(parentId)
    val start = offset.coerceAtMost(parent.childIds.size)
    val end = minOf(parent.childIds.size.toLong(), start.toLong() + limit).toInt()
    val page = ArrayList<SyntaxNodeRecord>(end - start)
    for (index in start until end) page += nodes.getValue(parent.childIds[index])
    return SyntaxNodePage(parentId, start, Collections.unmodifiableList(page),
      if (end < parent.childIds.size) end else null)
  }

  fun ancestors(id: SyntaxNodeId, maxDepth: Int): List<SyntaxNodeRecord> {
    ensureOpen()
    require(maxDepth >= 0)
    val result = ArrayList<SyntaxNodeRecord>()
    var current = require(id)
    var depth = 0
    while (current.parentId != null && depth < maxDepth) {
      current = require(current.parentId!!)
      result += current
      depth++
    }
    return Collections.unmodifiableList(result)
  }

  fun smallestContaining(range: SyntaxByteRange): SyntaxNodeRecord? {
    ensureOpen()
    if (!require(rootId).range.contains(range)) return null
    var current = require(rootId)
    while (true) {
      val child = current.childIds.asSequence().map(nodes::getValue)
        .filter { it.range.contains(range) }
        .minByOrNull { it.range.length } ?: return current
      current = child
    }
  }



  /** Creates a new tree with one subtree replaced; the current tree remains immutable. */
  fun replaceSubtree(
    oldSubtreeRoot: SyntaxNodeId,
    replacementRecords: Collection<SyntaxNodeRecord>,
    replacementRootId: SyntaxNodeId,
  ): IndexedSyntaxTree {
    ensureOpen()
    val oldRoot = require(oldSubtreeRoot)
    require(oldSubtreeRoot != rootId) { "Replacing the file root requires a full tree rebuild" }
    val replacementIndex = LinkedHashMap<SyntaxNodeId, SyntaxNodeRecord>()
    replacementRecords.forEach { record ->
      require(replacementIndex.put(record.id, record) == null) { "Duplicate replacement node ID" }
    }
    val replacementRoot = replacementIndex[replacementRootId]
      ?: throw IllegalArgumentException("Replacement root is missing")
    require(replacementRoot.parentId == oldRoot.parentId) {
      "Replacement root must preserve the replaced subtree parent"
    }
    val removed = HashSet<SyntaxNodeId>()
    val stack = java.util.ArrayDeque<SyntaxNodeId>()
    stack.addLast(oldSubtreeRoot)
    while (stack.isNotEmpty()) {
      val id = stack.removeLast()
      if (removed.add(id)) nodes.getValue(id).childIds.forEach(stack::addLast)
    }
    require(replacementIndex.keys.none { it in nodes.keys && it !in removed }) {
      "Replacement node ID collides with a node outside the replaced subtree"
    }
    val result = LinkedHashMap<SyntaxNodeId, SyntaxNodeRecord>()
    nodes.values.filterNot { it.id in removed }.forEach { result[it.id] = it }
    replacementIndex.values.forEach { result[it.id] = it }
    val parentId = oldRoot.parentId!!
    val parent = result.getValue(parentId)
    result[parentId] = SyntaxNodeRecord(
      parent.id, parent.typeId, parent.range, parent.parentId,
      parent.childIds.map { if (it == oldSubtreeRoot) replacementRootId else it },
      parent.textHash,
    )
    val ancestorsToUpdate = LinkedHashSet<SyntaxNodeId>()
    ancestorsToUpdate += parentId
    ancestors(parentId, nodes.size).forEach { ancestorsToUpdate += it.id }
    ancestorsToUpdate.sortedByDescending { ancestors(it, nodes.size).size }.forEach { ancestorId ->
      val ancestor = result.getValue(ancestorId)
      var start = ancestor.range.start
      var end = ancestor.range.endExclusive
      ancestor.childIds.forEach { childId ->
        val childRange = result.getValue(childId).range
        start = minOf(start, childRange.start)
        end = maxOf(end, childRange.endExclusive)
      }
      val expanded = SyntaxByteRange(start, end)
      if (expanded != ancestor.range) {
        result[ancestorId] = SyntaxNodeRecord(
          ancestor.id, ancestor.typeId, expanded, ancestor.parentId,
          ancestor.childIds, ancestor.textHash,
        )
      }
    }
    return IndexedSyntaxTree(languageId, revision, rootId, result.values, typeRegistry)
  }

  /**
   * Returns a new tree after expanding changed nodes and their ancestors to contain all children.
   * Existing parent boundaries are preserved; this policy never shrinks ranges or removes
   * delimiters/trivia that may be owned by a parent node.
   */
  fun expandAncestorRanges(changedNodeIds: Set<SyntaxNodeId>): IndexedSyntaxTree {
    ensureOpen()
    if (changedNodeIds.isEmpty()) {
      return IndexedSyntaxTree(languageId, revision, rootId, nodes.values, typeRegistry)
    }
    val updated = LinkedHashMap<SyntaxNodeId, SyntaxNodeRecord>(nodes)
    val affectedAncestors = LinkedHashSet<SyntaxNodeId>()
    changedNodeIds.forEach { changedId ->
      require(changedId in nodes) { "Changed syntax node is missing: ${changedId.value}" }
      var parentId = require(changedId).parentId
      while (parentId != null) {
        affectedAncestors += parentId
        parentId = require(parentId).parentId
      }
    }
    val ordered = affectedAncestors.sortedByDescending { ancestors(it, nodes.size).size }
    ordered.forEach { parentId ->
      val parent = updated.getValue(parentId)
      var start = parent.range.start
      var end = parent.range.endExclusive
      parent.childIds.forEach { childId ->
        val childRange = updated.getValue(childId).range
        start = minOf(start, childRange.start)
        end = maxOf(end, childRange.endExclusive)
      }
      val expanded = SyntaxByteRange(start, end)
      if (expanded != parent.range) {
        updated[parentId] = SyntaxNodeRecord(
          parent.id, parent.typeId, expanded, parent.parentId, parent.childIds, parent.textHash,
        )
      }
    }
    return IndexedSyntaxTree(languageId, revision, rootId, updated.values, typeRegistry)
  }

  /** Creates a new tree with content hashes from exact UTF-8 byte slices. */
  fun withContentHashes(sourceUtf8: ByteArray): IndexedSyntaxTree {
    ensureOpen()
    val updated = nodes.values.map { node ->
      require(node.range.endExclusive <= sourceUtf8.size.toLong()) {
        "Node range exceeds supplied UTF-8 source: ${node.id.value}"
      }
      val start = node.range.start.toInt()
      val end = node.range.endExclusive.toInt()
      val hash = SyntaxContentHash.hash(sourceUtf8, start, end)
      SyntaxNodeRecord(node.id, node.typeId, node.range, node.parentId, node.childIds, hash)
    }
    return IndexedSyntaxTree(languageId, revision, rootId, updated, typeRegistry)
  }

  /** Rebuilds this immutable tree under a new revision and a validated injective ID mapping. */
  fun remapNodeIds(
    mapping: Map<SyntaxNodeId, SyntaxNodeId>,
    newRevision: String = revision,
  ): IndexedSyntaxTree {
    ensureOpen()
    require(newRevision.isNotBlank())
    require(mapping.values.distinct().size == mapping.size) { "Node ID mapping must be injective" }
    require(mapping.keys.all { it in nodes }) { "Node ID mapping contains an unknown source ID" }
    val records = nodes.values.map { node ->
      SyntaxNodeRecord(
        id = mapping[node.id] ?: node.id,
        typeId = node.typeId,
        range = node.range,
        parentId = node.parentId?.let { mapping[it] ?: it },
        childIds = node.childIds.map { mapping[it] ?: it },
        textHash = node.textHash,
      )
    }
    require(records.map { it.id }.distinct().size == records.size) {
      "Node ID mapping collides with an unmapped node ID"
    }
    return IndexedSyntaxTree(languageId, newRevision, mapping[rootId] ?: rootId, records, typeRegistry)
  }

  fun close() { closed.set(true) }

  private fun ensureOpen() {
    check(!closed.get()) { "Syntax tree is closed" }
  }

  private fun validateAcyclic(index: Map<SyntaxNodeId, SyntaxNodeRecord>) {
    val complete = HashSet<SyntaxNodeId>()
    val active = HashSet<SyntaxNodeId>()
    data class Frame(val id: SyntaxNodeId, val exiting: Boolean)
    index.keys.forEach { start ->
      if (start in complete) return@forEach
      val stack = java.util.ArrayDeque<Frame>()
      stack.addLast(Frame(start, false))
      while (stack.isNotEmpty()) {
        val frame = stack.removeLast()
        if (frame.exiting) {
          active.remove(frame.id)
          complete.add(frame.id)
          continue
        }
        if (frame.id in active) throw IllegalArgumentException("Cycle detected in syntax tree")
        if (frame.id in complete) continue
        active.add(frame.id)
        stack.addLast(Frame(frame.id, true))
        index.getValue(frame.id).childIds.asReversed().forEach { child ->
          if (child in active) throw IllegalArgumentException("Cycle detected in syntax tree")
          if (child !in complete) stack.addLast(Frame(child, false))
        }
      }
    }
  }
}

/** Single-flight lazy parse with atomic immutable publication and stable failure state. */
class SingleFlightLazyCompositeNode(
  override val elementType: LanguageElementTypeId,
  private val parser: (() -> Unit) -> List<String>,
) : LazyCompositeNode {
  private val monitor = Object()
  @Volatile private var currentState = LazyParseState.UNPARSED
  @Volatile private var publishedChildren: List<String>? = null
  @Volatile private var failure: Throwable? = null
  private var parsingThread: Thread? = null

  override val state: LazyParseState get() = currentState

  override fun materializeChildren(cancellation: () -> Unit): List<String> {
    synchronized(monitor) {
      while (currentState == LazyParseState.PARSING) {
        check(parsingThread !== Thread.currentThread()) { "Recursive lazy parse detected" }
        cancellation()
        try {
          monitor.wait(25L)
        } catch (interrupted: InterruptedException) {
          Thread.currentThread().interrupt()
          throw CancellationException("Interrupted while waiting for lazy syntax parsing")
        }
      }
      when (currentState) {
        LazyParseState.PARSED -> return publishedChildren!!
        LazyParseState.FAILED -> throw LazyParseFailureException(elementType, failure!!)
        LazyParseState.UNPARSED -> {
          currentState = LazyParseState.PARSING
          parsingThread = Thread.currentThread()
        }
        LazyParseState.PARSING -> error("Unreachable state")
      }
    }
    try {
      cancellation()
      val parsed = parser(cancellation).toList()
      cancellation()
      require(parsed.none { it.isBlank() })
      require(parsed.distinct().size == parsed.size)
      val immutable = Collections.unmodifiableList(parsed)
      synchronized(monitor) {
        publishedChildren = immutable
        parsingThread = null
        currentState = LazyParseState.PARSED
        monitor.notifyAll()
      }
      return immutable
    } catch (cancelled: CancellationException) {
      resetAfterCancellation()
      throw cancelled
    } catch (interrupted: InterruptedException) {
      Thread.currentThread().interrupt()
      resetAfterCancellation()
      throw CancellationException("Lazy syntax parsing was interrupted")
    } catch (error: Throwable) {
      synchronized(monitor) {
        failure = error
        parsingThread = null
        currentState = LazyParseState.FAILED
        monitor.notifyAll()
      }
      throw error
    }
  }

  private fun resetAfterCancellation() {
    synchronized(monitor) {
      failure = null
      parsingThread = null
      currentState = LazyParseState.UNPARSED
      monitor.notifyAll()
    }
  }
}

class LazyParseFailureException(
  val elementType: LanguageElementTypeId,
  cause: Throwable,
) : IllegalStateException("Lazy parse failed for element type: " + elementType.value, cause)

class ConservativeIncrementalReparsePolicy : IncrementalReparsePolicy {
  override fun decide(request: ReparseRequest): ReparseDecision {
    if (request.oldType != request.newType) return ReparseDecision.RebuildSubtree
    if (request.oldTextHash == request.newTextHash && !request.rangeLengthChanged) {
      return ReparseDecision.ReuseUnchanged
    }
    return ReparseDecision.ReparseInPlace
  }
}


/** Validating parser-output builder; parent nodes must be registered before their children. */
class SyntaxTreeBuilder(
  private val languageId: String,
  private val revision: String,
  private val registry: LanguageElementTypeRegistry,
  private val rootId: SyntaxNodeId,
) {
  private data class MutableNode(
    val id: SyntaxNodeId,
    val typeId: LanguageElementTypeId,
    val range: SyntaxByteRange,
    val parentId: SyntaxNodeId?,
    val textHash: Long,
    val children: MutableList<SyntaxNodeId> = ArrayList(),
  )

  private val nodes = LinkedHashMap<SyntaxNodeId, MutableNode>()
  private var built = false

  init {
    require(languageId == registry.languageId)
    require(revision.isNotBlank())
  }

  fun addNode(
    id: SyntaxNodeId,
    typeId: LanguageElementTypeId,
    range: SyntaxByteRange,
    parentId: SyntaxNodeId?,
    textHash: Long,
  ): SyntaxTreeBuilder {
    check(!built) { "Syntax tree builder has already been consumed" }
    val type = registry.require(typeId)
    require(type.languageId == languageId)
    require((type.shape == LanguageElementShape.FILE) == (id == rootId)) {
      "Only the designated root may use the file element type"
    }
    val parent = parentId?.let { nodes[it] }
    require(parentId == null || parent != null) {
      "Parent must be added before child: " + parentId?.value
    }
    require(nodes.putIfAbsent(id, MutableNode(id, typeId, range, parentId, textHash)) == null) {
      "Duplicate syntax node ID: " + id.value
    }
    parent?.children?.add(id)
    return this
  }

  fun build(): IndexedSyntaxTree {
    check(!built) { "Syntax tree builder has already been consumed" }
    built = true
    val records = nodes.values.map { node ->
      SyntaxNodeRecord(node.id, node.typeId, node.range, node.parentId, node.children, node.textHash)
    }
    return IndexedSyntaxTree(languageId, revision, rootId, records, registry)
  }
}
