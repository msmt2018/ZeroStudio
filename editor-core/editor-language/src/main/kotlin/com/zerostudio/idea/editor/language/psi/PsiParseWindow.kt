package com.zerostudio.idea.editor.language.psi

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.charset.StandardCharsets

/**
 * Bounded immutable text projection acquired from one DocumentSnapshot version.
 *
 * The document's canonical coordinates remain UTF-8 byte offsets. Parser/AST coordinates are
 * UTF-16 offsets local to [text]. A window never materializes the full document.
 */
class PsiParseWindow internal constructor(
  val documentId: String,
  val documentVersion: Long,
  val byteRange: TextRange,
  val text: String,
) {
  init {
    require(documentId.isNotBlank())
    require(documentVersion >= 0L)
    require(byteRange.length >= 0L)
  }

  val utf16Length: Int get() = text.length
  val utf8Length: Int get() = text.toByteArray(StandardCharsets.UTF_8).size

  companion object {
    suspend fun read(
      snapshot: DocumentSnapshot,
      startByteOffset: Long = 0L,
      maxBytes: Int = DocumentSnapshot.DEFAULT_MAX_READ_BYTES,
    ): PsiParseWindow {
      require(startByteOffset in 0L..snapshot.byteLength)
      require(maxBytes > 0)
      currentCoroutineContext().ensureActive()
      val requestedEnd = minOf(snapshot.byteLength, startByteOffset + maxBytes.toLong())
      val chunk = snapshot.read(
        TextRange(TextOffset(startByteOffset), TextOffset(requestedEnd)),
        maxBytes,
      )
      currentCoroutineContext().ensureActive()
      require(chunk.range.start.byteOffset == startByteOffset) {
        "Snapshot returned a chunk with an unexpected starting byte offset"
      }
      require(chunk.text.toByteArray(StandardCharsets.UTF_8).size <= maxBytes) {
        "Snapshot violated the bounded UTF-8 read limit"
      }
      require(chunk.range.length == chunk.text.toByteArray(StandardCharsets.UTF_8).size.toLong()) {
        "Snapshot chunk range does not match its UTF-8 payload length"
      }
      return PsiParseWindow(
        documentId = snapshot.documentId.value,
        documentVersion = snapshot.version.value,
        byteRange = chunk.range,
        text = chunk.text,
      )
    }
  }
}

/** Concrete bounded builder. It owns no document or snapshot resources. */
internal class DefaultPsiParseBuilder(
  override val sourceWindow: String,
  override val lexer: PsiLexer,
) : PsiParseBuilder {
  private val mutableErrors = ArrayList<PsiParseError>()
  private var nodesCreated = 0L

  override val windowStartOffset: Int = 0
  override val windowEndOffset: Int = sourceWindow.length
  override val consumedByteLength: Long =
    sourceWindow.toByteArray(StandardCharsets.UTF_8).size.toLong()
  override val createdNodeCount: Long get() = nodesCreated
  override val errorCount: Long get() = mutableErrors.size.toLong()
  val errors: List<PsiParseError> get() = mutableErrors.toList()

  override fun error(range: PsiTextRange, message: String, code: String) {
    require(range.endOffset <= sourceWindow.length)
    require(message.isNotBlank())
    require(code.isNotBlank())
    mutableErrors += PsiParseError(range, message, code)
  }

  override fun createNode(
    type: PsiElementType,
    range: PsiTextRange,
    children: List<PsiAstNode>,
  ): PsiAstNode {
    require(range.endOffset <= sourceWindow.length) {
      "AST node range exceeds the bounded parse window"
    }
    val node = PsiAstNode(type, range, children.toList())
    nodesCreated++
    return node
  }
}

/**
 * Runs a registered parser against one bounded snapshot window and publishes only if the
 * document/version ticket remains current. The caller retains ownership of [snapshot].
 */
class PsiParserRuntime(
  private val coordinator: VersionedPsiParseCoordinator,
) {
  suspend fun parse(
    project: PsiProject,
    definition: PsiParserDefinition,
    snapshot: DocumentSnapshot,
    startByteOffset: Long = 0L,
    maxBytes: Int = DocumentSnapshot.DEFAULT_MAX_READ_BYTES,
    ticket: VersionedPsiParseCoordinator.ParseTicket =
      coordinator.begin(snapshot.documentId.value, snapshot.version.value),
  ): VersionedPsiParseCoordinator.ParseResult? {
    require(!project.isDisposed) { "Cannot parse for a disposed project" }
    definition.validate()
    require(ticket.documentId == snapshot.documentId.value)
    require(ticket.documentVersion == snapshot.version.value)
    ticket.ensureActive()
    currentCoroutineContext().ensureActive()

    val startedAt = System.nanoTime()
    val window = PsiParseWindow.read(snapshot, startByteOffset, maxBytes)
    ticket.ensureActive()
    currentCoroutineContext().ensureActive()

    val lexer = definition.createLexer(project)
    lexer.start(window.text)
    val builder = DefaultPsiParseBuilder(window.text, lexer)
    val root = definition.createParser(project).parse(definition.fileNodeType, builder)
    ticket.ensureActive()
    currentCoroutineContext().ensureActive()

    require(root.elementType == definition.fileNodeType) {
      "Parser returned a root node with an unexpected element type"
    }
    require(root.range.endOffset <= window.text.length) {
      "Parser returned a root node outside the bounded source window"
    }

    val elapsed = (System.nanoTime() - startedAt).coerceAtLeast(0L)
    val result = VersionedPsiParseCoordinator.ParseResult(
      documentId = window.documentId,
      documentVersion = window.documentVersion,
      windowStartOffset = Math.toIntExact(window.byteRange.start.byteOffset),
      windowEndOffset = Math.toIntExact(window.byteRange.end.byteOffset),
      root = root,
      errors = builder.errors,
      parsingTimeNs = elapsed,
    )
    ParsingDiagnostics.registerParse(builder, definition.language, elapsed)
    return if (coordinator.isCurrent(ticket)) result else null
  }

  fun publish(
    ticket: VersionedPsiParseCoordinator.ParseTicket,
    result: VersionedPsiParseCoordinator.ParseResult,
    consumer: (VersionedPsiParseCoordinator.ParseResult) -> Unit,
  ): Boolean = coordinator.publish(ticket, result, consumer)
}
