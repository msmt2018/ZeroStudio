package com.zerostudio.idea.editor.language.psi

import java.util.IdentityHashMap
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Project boundary for the standalone PSI runtime. Implementations own the lifecycle of the
 * registries and services exposed here; the PSI core does not depend on Android or UI classes.
 */
interface PsiProject {
  val stableId: String
  val isDisposed: Boolean
  val extensionRegistry: PsiExtensionRegistry
  val navigationService: PsiNavigationService
  val reparseScheduler: PsiReparseScheduler
  val filePropertyStore: PsiFilePropertyStore
}

interface PsiNavigationService {
  fun canNavigate(element: PsiElement): Boolean
  fun navigate(element: PsiElement, offset: Int, requestFocus: Boolean)
}

interface PsiReparseScheduler {
  fun schedule(file: PsiVirtualFile, previousLanguage: PsiLanguage, newLanguage: PsiLanguage)
  fun cancel(file: PsiVirtualFile)
}

interface PsiFilePropertyStore {
  fun read(fileStableId: String, propertyId: String, schemaVersion: Int): ByteArray?
  fun write(fileStableId: String, propertyId: String, schemaVersion: Int, value: ByteArray): Boolean
  fun remove(fileStableId: String, propertyId: String)
}

interface PsiVirtualFile {
  val stableId: String
  val path: String
}

class PsiExtensionRegistry {
  private val lock = Any()
  private val entries = LinkedHashMap<String, Any>()

  fun register(extensionId: String, extension: Any): AutoCloseable {
    require(extensionId.isNotBlank())
    synchronized(lock) {
      check(!entries.containsKey(extensionId)) { "PSI extension is already registered: $extensionId" }
      entries[extensionId] = extension
    }
    val closed = AtomicBoolean(false)
    return AutoCloseable {
      if (closed.compareAndSet(false, true)) {
        synchronized(lock) {
          if (entries[extensionId] === extension) entries.remove(extensionId)
        }
      }
    }
  }

  fun <T : Any> all(type: Class<T>): List<T> = synchronized(lock) {
    entries.values.filter(type::isInstance).map(type::cast)
  }

  fun close() {
    synchronized(lock) { entries.clear() }
  }
}

data class PsiLanguage(
  val id: String,
  val displayName: String = id,
) {
  init {
    require(id.isNotBlank())
    require(displayName.isNotBlank())
  }
}

data class PsiTextRange(
  val startOffset: Int,
  val endOffset: Int,
) {
  init {
    require(startOffset >= 0) { "Range start must not be negative" }
    require(endOffset >= startOffset) { "Range end must not precede its start" }
  }

  val length: Int get() = endOffset - startOffset
  val isEmpty: Boolean get() = startOffset == endOffset

  fun contains(offset: Int): Boolean = offset >= startOffset && offset < endOffset

  fun contains(other: PsiTextRange): Boolean =
    other.startOffset >= startOffset && other.endOffset <= endOffset

  fun intersects(other: PsiTextRange): Boolean =
    startOffset < other.endOffset && other.startOffset < endOffset

  fun substring(text: CharSequence): String {
    require(endOffset <= text.length) { "Range exceeds text length" }
    return text.subSequence(startOffset, endOffset).toString()
  }

  companion object {
    fun from(startOffset: Int, length: Int): PsiTextRange {
      require(length >= 0)
      return PsiTextRange(startOffset, Math.addExact(startOffset, length))
    }
  }
}

interface PsiElement {
  val project: PsiProject
  val text: CharSequence
  val textRange: PsiTextRange
  val isValid: Boolean
  val textLength: Int get() = text.length
  fun replaceText(range: PsiTextRange, newText: String): PsiElement
}

interface PsiLanguageInjectionHost : PsiElement

interface PsiElementManipulator<T : PsiElement> {
  fun getRangeInElement(element: T): PsiTextRange
}

abstract class AbstractElementManipulator<T : PsiElement> : PsiElementManipulator<T>

object ElementManipulators {
  private data class Entry(
    val id: Long,
    val elementType: Class<out PsiElement>,
    val manipulator: PsiElementManipulator<out PsiElement>,
  )

  private val lock = Any()
  private val nextId = AtomicLong(1L)
  private val entries = ArrayList<Entry>()

  fun <T : PsiElement> register(
    elementType: Class<T>,
    manipulator: PsiElementManipulator<T>,
  ): AutoCloseable {
    val entry = Entry(nextId.getAndIncrement(), elementType, manipulator)
    synchronized(lock) { entries += entry }
    val closed = AtomicBoolean(false)
    return AutoCloseable {
      if (closed.compareAndSet(false, true)) {
        synchronized(lock) { entries.removeAll { it.id == entry.id } }
      }
    }
  }

  fun <T : PsiElement> getManipulator(element: T): PsiElementManipulator<T> {
    val selected = synchronized(lock) {
      entries.asSequence()
        .filter { it.elementType.isInstance(element) }
        .minByOrNull { inheritanceDistance(element.javaClass, it.elementType) }
    } ?: throw IllegalArgumentException("No element manipulator registered for ${element.javaClass.name}")
    @Suppress("UNCHECKED_CAST")
    return selected.manipulator as PsiElementManipulator<T>
  }

  fun getValueText(element: PsiElement): String {
    val range = getManipulator(element).getRangeInElement(element)
    require(element.textRange.contains(range)) { "Manipulator range is outside its PSI element" }
    val relative = PsiTextRange(
      range.startOffset - element.textRange.startOffset,
      range.endOffset - element.textRange.startOffset,
    )
    return relative.substring(element.text)
  }

  fun handleContentChange(element: PsiElement, newContent: String): PsiElement {
    val range = getManipulator(element).getRangeInElement(element)
    require(element.textRange.contains(range)) { "Manipulator range is outside its PSI element" }
    return element.replaceText(range, newContent)
  }

  private fun inheritanceDistance(actual: Class<*>, target: Class<*>): Int {
    if (actual == target) return 0
    val visited = HashSet<Class<*>>()
    val queue = ArrayDeque<Pair<Class<*>, Int>>()
    queue.add(actual to 0)
    while (queue.isNotEmpty()) {
      val (type, distance) = queue.removeFirst()
      if (!visited.add(type)) continue
      if (type == target) return distance
      type.superclass?.let { queue.add(it to distance + 1) }
      type.interfaces.forEach { queue.add(it to distance + 1) }
    }
    return Int.MAX_VALUE
  }
}

abstract class LiteralTextEscaper<T : PsiLanguageInjectionHost>(
  protected val host: T,
) {
  abstract fun decode(rangeInsideHost: PsiTextRange, outChars: StringBuilder): Boolean
  abstract fun getOffsetInHost(offsetInDecoded: Int, rangeInsideHost: PsiTextRange): Int

  companion object {
    fun <T : PsiLanguageInjectionHost> createSimple(host: T): LiteralTextEscaper<T> =
      SimpleLiteralTextEscaper(host)
  }

  private class SimpleLiteralTextEscaper<T : PsiLanguageInjectionHost>(
    host: T,
  ) : LiteralTextEscaper<T>(host) {
    override fun decode(rangeInsideHost: PsiTextRange, outChars: StringBuilder): Boolean {
      if (!host.textRange.contains(rangeInsideHost)) return false
      val start = rangeInsideHost.startOffset - host.textRange.startOffset
      val end = rangeInsideHost.endOffset - host.textRange.startOffset
      if (start < 0 || end > host.text.length) return false
      outChars.append(host.text, start, end)
      return true
    }

    override fun getOffsetInHost(offsetInDecoded: Int, rangeInsideHost: PsiTextRange): Int {
      if (!host.textRange.contains(rangeInsideHost)) return -1
      if (offsetInDecoded < 0 || offsetInDecoded >= rangeInsideHost.length) return -1
      return rangeInsideHost.startOffset + offsetInDecoded
    }
  }
}

data class PsiElementType(
  val debugName: String,
  val language: PsiLanguage,
) {
  init { require(debugName.isNotBlank()) }
}

interface PsiLexer
fun interface PsiParser {
  fun parse(root: PsiElementType, builder: PsiAstBuilder): PsiAstNode
}

interface PsiParserDefinition {
  val language: PsiLanguage
  val fileNodeType: PsiElementType
  val whitespaceTokens: Set<PsiElementType>
  val commentTokens: Set<PsiElementType>
  val stringLiteralTokens: Set<PsiElementType>
  fun createLexer(project: PsiProject): PsiLexer
  fun createParser(project: PsiProject): PsiParser
}

class PsiAstBuilder(
  val windowStartOffset: Int,
  val windowEndOffset: Int,
) {
  init {
    require(windowStartOffset >= 0)
    require(windowEndOffset >= windowStartOffset)
  }

  fun createNode(type: PsiElementType, range: PsiTextRange): PsiAstNode {
    require(range.startOffset >= windowStartOffset && range.endOffset <= windowEndOffset)
    return PsiAstNode(type, range)
  }
}

class PsiParserDefinitionRegistry(
  private val project: PsiProject,
) : AutoCloseable {
  private data class Entry(val id: Long, val definition: PsiParserDefinition, val priority: Int)
  private val lock = Any()
  private val nextId = AtomicLong(1L)
  private val entries = ArrayList<Entry>()
  private var closed = false

  fun register(definition: PsiParserDefinition, priority: Int = 0): AutoCloseable {
    check(!project.isDisposed) { "Cannot register a parser definition for a disposed project" }
    val entry = Entry(nextId.getAndIncrement(), definition, priority)
    synchronized(lock) {
      check(!closed) { "Parser definition registry is closed" }
      entries += entry
    }
    val registrationClosed = AtomicBoolean(false)
    return AutoCloseable {
      if (registrationClosed.compareAndSet(false, true)) {
        synchronized(lock) { entries.removeAll { it.id == entry.id } }
      }
    }
  }

  fun find(language: PsiLanguage): PsiParserDefinition? = synchronized(lock) {
    check(!closed) { "Parser definition registry is closed" }
    entries.asSequence()
      .filter { it.definition.language.id == language.id }
      .sortedWith(compareByDescending<Entry> { it.priority }.thenBy { it.id })
      .firstOrNull()
      ?.definition
  }

  fun all(): List<PsiParserDefinition> = synchronized(lock) {
    check(!closed) { "Parser definition registry is closed" }
    entries.sortedWith(compareByDescending<Entry> { it.priority }.thenBy { it.id })
      .map { it.definition }
  }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      entries.clear()
    }
  }
}

class PsiAstNode(
  val elementType: PsiElementType,
  val textRange: PsiTextRange,
  children: List<PsiAstNode> = emptyList(),
) {
  val children: List<PsiAstNode> = children.toList()

  init {
    var previousEnd = textRange.startOffset
    this.children.forEach { child ->
      require(textRange.contains(child.textRange)) { "AST child range must be inside its parent" }
      require(child.textRange.startOffset >= previousEnd) { "AST children must be ordered and non-overlapping" }
      previousEnd = child.textRange.endOffset
    }
  }
}

class PsiAstTree(
  val root: PsiAstNode,
  sourceText: CharSequence,
  val windowStartOffset: Int = 0,
) {
  private val source = sourceText.toString()
  private val parentByNode = IdentityHashMap<PsiAstNode, PsiAstNode?>()
  private val nodes = IdentityHashMap<PsiAstNode, Boolean>()

  init {
    require(windowStartOffset >= 0)
    val windowEnd = Math.addExact(windowStartOffset, source.length)
    require(root.textRange.startOffset >= windowStartOffset && root.textRange.endOffset <= windowEnd) {
      "AST root range must fit within its source window"
    }
    index(root, null)
  }

  fun findDeepestNodeAt(offset: Int): PsiAstNode? {
    if (!root.textRange.contains(offset)) return null
    var current = root
    while (true) {
      val child = current.children.firstOrNull { it.textRange.contains(offset) } ?: return current
      current = child
    }
  }

  fun findNodeAt(offset: Int, elementType: PsiElementType): PsiAstNode? {
    var node = findDeepestNodeAt(offset)
    while (node != null) {
      if (node.elementType == elementType) return node
      node = parentByNode[node]
    }
    return null
  }

  fun findParentOf(node: PsiAstNode): PsiAstNode? {
    require(nodes.containsKey(node)) { "Node does not belong to this AST tree" }
    return parentByNode[node]
  }

  fun textOf(node: PsiAstNode): CharSequence {
    require(nodes.containsKey(node)) { "Node does not belong to this AST tree" }
    val start = node.textRange.startOffset - windowStartOffset
    val end = node.textRange.endOffset - windowStartOffset
    return source.subSequence(start, end)
  }

  fun contains(node: PsiAstNode): Boolean = nodes.containsKey(node)

  private fun index(node: PsiAstNode, parent: PsiAstNode?) {
    require(!nodes.containsKey(node)) { "An AST node cannot appear more than once in a tree" }
    nodes[node] = true
    parentByNode[node] = parent
    node.children.forEach { index(it, node) }
  }
}

class PsiAstElement private constructor(
  override val project: PsiProject,
  private val tree: PsiAstTree,
  private val node: PsiAstNode,
  private val parentElement: PsiAstElement?,
  private val wrappers: IdentityHashMap<PsiAstNode, PsiAstElement>,
) : PsiElement {
  override val text: CharSequence get() = tree.textOf(node)
  override val textRange: PsiTextRange get() = node.textRange
  override val isValid: Boolean get() = !project.isDisposed && tree.contains(node)
  val parent: PsiElement? get() = parentElement
  val children: List<PsiElement>
    get() = node.children.map { child ->
      wrappers[child] ?: PsiAstElement(project, tree, child, this, wrappers).also {
        wrappers[child] = it
      }
    }

  fun findElementAt(offset: Int): PsiElement? {
    val target = tree.findDeepestNodeAt(offset) ?: return null
    var cursor: PsiAstNode? = target
    while (cursor != null) {
      wrappers[cursor]?.let { return it }
      cursor = tree.findParentOf(cursor)
    }
    return wrapPath(target)
  }

  override fun replaceText(range: PsiTextRange, newText: String): PsiElement {
    require(isValid) { "Cannot modify an invalid PSI element" }
    require(textRange.contains(range)) { "Replacement range is outside the PSI element" }
    throw UnsupportedOperationException("AST-backed PSI mutation must be performed by a PSI transaction")
  }

  private fun wrapPath(target: PsiAstNode): PsiAstElement {
    val parentNode = tree.findParentOf(target)
    val parentWrapper = if (parentNode == null) this else wrapperFor(parentNode)
    return wrapperFor(target, parentWrapper)
  }

  private fun wrapperFor(target: PsiAstNode, parent: PsiAstElement? = null): PsiAstElement {
    wrappers[target]?.let { return it }
    val resolvedParent = parent ?: tree.findParentOf(target)?.let(::wrapperFor)
    return PsiAstElement(project, tree, target, resolvedParent, wrappers).also { wrappers[target] = it }
  }

  companion object {
    fun create(project: PsiProject, tree: PsiAstTree): PsiAstElement {
      check(!project.isDisposed) { "Cannot create PSI for a disposed project" }
      val wrappers = IdentityHashMap<PsiAstNode, PsiAstElement>()
      return PsiAstElement(project, tree, tree.root, null, wrappers).also {
        wrappers[tree.root] = it
      }
    }
  }
}

data class PsiParseCancellationToken internal constructor(
  val documentId: String,
  val documentVersion: Long,
  internal val generation: Long,
  private val cancelledFlag: AtomicBoolean,
) {
  val isCancelled: Boolean get() = cancelledFlag.get()
  internal fun cancel() { cancelledFlag.set(true) }
}

class VersionedPsiParseCoordinator {
  data class ParseResult(
    val documentId: String,
    val documentVersion: Long,
    val windowStartOffset: Int,
    val windowEndOffset: Int,
    val root: PsiAstNode,
    val errors: List<String>,
    val parsingTimeNs: Long,
    val sourceWindow: String = "",
  ) {
    init {
      require(documentId.isNotBlank())
      require(documentVersion >= 0L)
      require(windowStartOffset >= 0)
      require(windowEndOffset >= windowStartOffset)
      require(parsingTimeNs >= 0L)
      require(sourceWindow.isEmpty() || sourceWindow.length == windowEndOffset - windowStartOffset)
    }
  }

  private val lock = Any()
  private val generations = HashMap<String, Long>()
  private val active = HashMap<String, PsiParseCancellationToken>()
  private val nextGeneration = AtomicLong(1L)

  fun begin(documentId: String, documentVersion: Long): PsiParseCancellationToken {
    require(documentId.isNotBlank())
    require(documentVersion >= 0L)
    synchronized(lock) {
      active.remove(documentId)?.cancel()
      val token = PsiParseCancellationToken(
        documentId = documentId,
        documentVersion = documentVersion,
        generation = nextGeneration.getAndIncrement(),
        cancelledFlag = AtomicBoolean(false),
      )
      generations[documentId] = token.generation
      active[documentId] = token
      return token
    }
  }

  fun isCurrent(token: PsiParseCancellationToken): Boolean = synchronized(lock) {
    !token.isCancelled &&
      active[token.documentId] === token &&
      generations[token.documentId] == token.generation
  }

  fun publish(
    token: PsiParseCancellationToken,
    result: ParseResult,
    deliver: (ParseResult) -> Unit,
  ): Boolean {
    if (result.documentId != token.documentId || result.documentVersion != token.documentVersion) {
      return false
    }
    synchronized(lock) {
      if (token.isCancelled || active[token.documentId] !== token ||
        generations[token.documentId] != token.generation) {
        return false
      }
      active.remove(token.documentId)
    }
    deliver(result)
    return true
  }

  fun cancel(documentId: String) {
    synchronized(lock) {
      active.remove(documentId)?.cancel()
      generations.remove(documentId)
    }
  }

  fun close() {
    synchronized(lock) {
      active.values.forEach(PsiParseCancellationToken::cancel)
      active.clear()
      generations.clear()
    }
  }
}

class PsiParseResultStore(
  private val maxDocuments: Int = 256,
) : AutoCloseable {
  private val lock = Any()
  private val results = LinkedHashMap<String, VersionedPsiParseCoordinator.ParseResult>(16, 0.75f, true)
  private var closed = false

  init { require(maxDocuments > 0) }

  fun put(result: VersionedPsiParseCoordinator.ParseResult): Boolean = synchronized(lock) {
    check(!closed) { "PSI parse result store is closed" }
    val current = results[result.documentId]
    if (current != null && current.documentVersion >= result.documentVersion) return false
    results[result.documentId] = result
    while (results.size > maxDocuments) {
      val eldest = results.entries.iterator()
      eldest.next()
      eldest.remove()
    }
    true
  }

  fun get(documentId: String, minimumVersion: Long? = null): VersionedPsiParseCoordinator.ParseResult? =
    synchronized(lock) {
      check(!closed) { "PSI parse result store is closed" }
      val result = results[documentId] ?: return@synchronized null
      if (minimumVersion != null && result.documentVersion < minimumVersion) return@synchronized null
      result
    }

  fun size(): Int = synchronized(lock) { results.size }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      results.clear()
    }
  }
}

interface PsiResolveResult {
  val element: PsiElement?
  val isValidResult: Boolean
}

object EmptyResolveResult : PsiResolveResult {
  override val element: PsiElement? = null
  override val isValidResult: Boolean = false
  val INSTANCE: EmptyResolveResult get() = this
}
