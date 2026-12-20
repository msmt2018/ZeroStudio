package com.zerostudio.idea.editor.language.structure

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashSet

/**
 * Stable identity of one element inside a single program-structure snapshot.
 *
 * An element ID is only valid together with its [DocumentId], [DocumentVersion] and frontend
 * revision. It must not be persisted as a cross-version symbol identity.
 */
@JvmInline
value class ProgramElementId(val value: String) {
  init {
    require(value.isNotBlank()) { "Program element ID must not be blank" }
  }
}

/**
 * Language-neutral structural categories. Frontends may add their own qualified kind names
 * without forcing every language to share one exhaustive enum.
 */
enum class ProgramElementCategory {
  FILE,
  MODULE,
  PACKAGE,
  NAMESPACE,
  DECLARATION,
  EXPRESSION,
  STATEMENT,
  TYPE,
  PARAMETER,
  REFERENCE,
  COMMENT,
  WHITESPACE,
  TOKEN,
  ERROR,
  OTHER,
}

/** Source origin of a structure element. */
enum class ProgramElementOrigin {
  SOURCE,
  GENERATED,
  INJECTED,
  DECOMPILED,
  SYNTHETIC,
}

/**
 * Immutable, frontend-neutral description of one program element.
 *
 * Child IDs are intentionally flat rather than recursively nested. This avoids recursive object
 * graphs, permits bounded child paging and allows frontends to retain their native tree privately.
 */
class ProgramElement(
  val id: ProgramElementId,
  val category: ProgramElementCategory,
  val languageKind: String,
  val range: TextRange,
  val selectionRange: TextRange = range,
  val name: String? = null,
  val parentId: ProgramElementId? = null,
  childIds: List<ProgramElementId> = emptyList(),
  flags: Set<String> = emptySet(),
  val origin: ProgramElementOrigin = ProgramElementOrigin.SOURCE,
) {
  val childIds: List<ProgramElementId> =
    Collections.unmodifiableList(childIds.toList())
  val flags: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(flags))

  init {
    require(languageKind.isNotBlank()) { "Language-specific element kind must not be blank" }
    require(selectionRange.start.byteOffset >= range.start.byteOffset)
    require(selectionRange.end.byteOffset <= range.end.byteOffset)
    require(this.childIds.distinct().size == this.childIds.size) {
      "A program element cannot list the same child more than once"
    }
    require(this.flags.none { it.isBlank() }) { "Element flags must not be blank" }
  }

  override fun equals(other: Any?): Boolean =
    other is ProgramElement &&
      id == other.id &&
      category == other.category &&
      languageKind == other.languageKind &&
      range == other.range &&
      selectionRange == other.selectionRange &&
      name == other.name &&
      parentId == other.parentId &&
      childIds == other.childIds &&
      flags == other.flags &&
      origin == other.origin

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + category.hashCode()
    result = 31 * result + languageKind.hashCode()
    result = 31 * result + range.hashCode()
    result = 31 * result + selectionRange.hashCode()
    result = 31 * result + (name?.hashCode() ?: 0)
    result = 31 * result + (parentId?.hashCode() ?: 0)
    result = 31 * result + childIds.hashCode()
    result = 31 * result + flags.hashCode()
    result = 31 * result + origin.hashCode()
    return result
  }

  override fun toString(): String =
    "ProgramElement(id=$id, category=$category, languageKind=$languageKind, range=$range, " +
      "selectionRange=$selectionRange, name=$name, parentId=$parentId, childIds=$childIds, " +
      "flags=$flags, origin=$origin)"
}

/** Completeness of a bounded structure result. */
enum class ProgramStructureCompleteness {
  COMPLETE,
  PARTIAL,
  TRUNCATED,
}

/**
 * A bounded page of direct child elements.
 *
 * [nextOffset] is null only when the provider has reached the end of this parent's children.
 * A non-null continuation must be strictly greater than [startOffset].
 */
class ProgramElementPage(
  val parentId: ProgramElementId,
  val startOffset: Long,
  elements: List<ProgramElement>,
  val nextOffset: Long?,
  val completeness: ProgramStructureCompleteness,
) {
  val elements: List<ProgramElement> =
    Collections.unmodifiableList(elements.toList())

  init {
    require(startOffset >= 0L)
    require(this.elements.isNotEmpty() || nextOffset == null) {
      "An empty page cannot advertise a continuation"
    }
    require(nextOffset == null || nextOffset > startOffset) {
      "Child page continuation must advance"
    }
    require(this.elements.map { it.id }.distinct().size == this.elements.size) {
      "A child page cannot contain duplicate element IDs"
    }
    require(this.elements.all { it.parentId == parentId }) {
      "Every child page element must refer to the requested parent"
    }
    require(completeness != ProgramStructureCompleteness.TRUNCATED || nextOffset != null) {
      "A truncated child page must expose a continuation"
    }
  }
}

/**
 * Resource limits for structure construction and traversal.
 *
 * The limits are hard upper bounds for one request, not estimates of JVM heap usage.
 */
data class ProgramStructureBudget(
  val maxElements: Int = DEFAULT_MAX_ELEMENTS,
  val maxDepth: Int = DEFAULT_MAX_DEPTH,
  val maxReadBytes: Long = DEFAULT_MAX_READ_BYTES,
  val childPageSize: Int = DEFAULT_CHILD_PAGE_SIZE,
) {
  init {
    require(maxElements > 0)
    require(maxDepth > 0)
    require(maxReadBytes > 0L)
    require(childPageSize > 0)
  }

  companion object {
    const val DEFAULT_MAX_ELEMENTS = 100_000
    const val DEFAULT_MAX_DEPTH = 512
    const val DEFAULT_MAX_READ_BYTES = 4L * 1024L * 1024L
    const val DEFAULT_CHILD_PAGE_SIZE = 512
  }
}

/** Input pinned to one immutable document version. The snapshot is borrowed, never closed here. */
data class ProgramStructureRequest(
  val snapshot: DocumentSnapshot,
  val language: LanguageDescriptor,
  val requestedRange: TextRange? = null,
  val budget: ProgramStructureBudget = ProgramStructureBudget(),
) {
  init {
    require(snapshot.byteLength >= 0L)
    requestedRange?.let { range ->
      require(range.end.byteOffset <= snapshot.byteLength) {
        "Requested structure range exceeds the document snapshot"
      }
    }
  }
}

/**
 * Immutable-version view over a frontend's native PSI/AST/CST or metadata tree.
 *
 * Implementations own their native parse resources and must release them on close. Callers must
 * not retain an element or child page beyond the lifetime of this snapshot unless they copy its
 * neutral immutable values. Accessors must reject use after close.
 */
interface ProgramStructureSnapshot : AutoCloseable {
  val documentId: DocumentId
  val documentVersion: DocumentVersion
  val language: LanguageDescriptor
  val frontendId: String
  val frontendRevision: String
  val rootId: ProgramElementId
  val completeness: ProgramStructureCompleteness

  /** Returns null when the ID is not part of this snapshot. */
  fun element(id: ProgramElementId): ProgramElement?

  /**
   * Reads at most [limit] direct children starting at the zero-based [offset].
   * Implementations must not materialize all children just to satisfy a bounded request.
   */
  fun children(
    parentId: ProgramElementId,
    offset: Long = 0L,
    limit: Int,
  ): ProgramElementPage

  override fun close()
}

/**
 * Pluggable source of PSI-like program structure.
 *
 * Implementations may wrap native PSI, compiler ASTs, parsers, incremental syntax trees or
 * metadata models. Native frontend types must not escape this adapter boundary.
 */
interface ProgramStructureProvider : AutoCloseable {
  val id: String
  val revision: String
  val priority: Int get() = 0
  val supportedLanguages: Set<com.zerostudio.idea.editor.api.language.LanguageId>

  fun supports(language: LanguageDescriptor): Boolean =
    language.id in supportedLanguages

  suspend fun open(request: ProgramStructureRequest): ProgramStructureSnapshot

  override fun close()
}

/** Validates snapshot identity and basic structural invariants against its originating request. */
fun ProgramStructureSnapshot.validateAgainst(request: ProgramStructureRequest) {
  require(frontendId.isNotBlank()) { "Frontend ID must not be blank" }
  require(frontendRevision.isNotBlank()) { "Frontend revision must not be blank" }
  check(documentId == request.snapshot.documentId) {
    "Program structure belongs to another document"
  }
  check(documentVersion == request.snapshot.version) {
    "Program structure belongs to a stale document version"
  }
  check(language.id == request.language.id) {
    "Program structure belongs to another language"
  }
  val root = element(rootId) ?: error("Program structure root is missing")
  check(root.parentId == null) { "Program structure root must not have a parent" }
  check(root.range.end.byteOffset <= request.snapshot.byteLength) {
    "Program structure root exceeds the document snapshot"
  }
}
