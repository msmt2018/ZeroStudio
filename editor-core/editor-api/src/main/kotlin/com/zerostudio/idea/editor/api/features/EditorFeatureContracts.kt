package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

data class SearchQuery(
  val pattern: String,
  val options: SearchOptions = SearchOptions(),
)

data class SearchOptions(
  val regularExpression: Boolean = false,
  val caseSensitive: Boolean = false,
  val wholeWord: Boolean = false,
  val wrapAround: Boolean = true,
  val includeHiddenRanges: Boolean = false,
)

/**
 * A search result bound to one exact document version.
 *
 * [captures] is an immutable snapshot in provider-defined capture order. The API cannot validate
 * ranges against document bounds without the corresponding snapshot; consumers must reject stale
 * results before applying navigation or replacement.
 */
class SearchMatch(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val range: TextRange,
  val matchedText: String? = null,
  captures: List<TextRange> = emptyList(),
) {
  val captures: List<TextRange> = immutableFeatureList(captures)

  operator fun component1(): DocumentId = documentId
  operator fun component2(): DocumentVersion = documentVersion
  operator fun component3(): TextRange = range
  operator fun component4(): String? = matchedText
  operator fun component5(): List<TextRange> = captures

  fun copy(
    documentId: DocumentId = this.documentId,
    documentVersion: DocumentVersion = this.documentVersion,
    range: TextRange = this.range,
    matchedText: String? = this.matchedText,
    captures: List<TextRange> = this.captures,
  ): SearchMatch = SearchMatch(documentId, documentVersion, range, matchedText, captures)

  override fun equals(other: Any?): Boolean =
    other is SearchMatch && documentId == other.documentId &&
      documentVersion == other.documentVersion && range == other.range &&
      matchedText == other.matchedText && captures == other.captures

  override fun hashCode(): Int {
    var result = documentId.hashCode()
    result = 31 * result + documentVersion.hashCode()
    result = 31 * result + range.hashCode()
    result = 31 * result + (matchedText?.hashCode() ?: 0)
    result = 31 * result + captures.hashCode()
    return result
  }

  override fun toString(): String =
    "SearchMatch(documentId=$documentId, documentVersion=$documentVersion, range=$range, matchedText=$matchedText, captures=$captures)"
}

interface SearchProvider {
  suspend fun findNext(query: SearchQuery, from: TextOffset): SearchMatch?
  suspend fun findAll(query: SearchQuery, limit: Int? = null): List<SearchMatch>
  suspend fun replace(match: SearchMatch, replacement: String): Boolean
  suspend fun replaceAll(query: SearchQuery, replacement: String): Long
}

enum class DiffKind { INSERT, DELETE, MODIFY, EQUAL }

data class DiffHunk(
  val kind: DiffKind,
  val originalRange: TextRange,
  val modifiedRange: TextRange,
)

/**
 * Version-paired diff result. [hunks] is an immutable ordered snapshot; its range coordinates
 * belong respectively to the original and modified document snapshots.
 */
class DocumentDiff(
  val originalVersion: DocumentVersion,
  val modifiedVersion: DocumentVersion,
  hunks: List<DiffHunk>,
) {
  val hunks: List<DiffHunk> = immutableFeatureList(hunks)

  operator fun component1(): DocumentVersion = originalVersion
  operator fun component2(): DocumentVersion = modifiedVersion
  operator fun component3(): List<DiffHunk> = hunks

  fun copy(
    originalVersion: DocumentVersion = this.originalVersion,
    modifiedVersion: DocumentVersion = this.modifiedVersion,
    hunks: List<DiffHunk> = this.hunks,
  ): DocumentDiff = DocumentDiff(originalVersion, modifiedVersion, hunks)

  override fun equals(other: Any?): Boolean =
    other is DocumentDiff && originalVersion == other.originalVersion &&
      modifiedVersion == other.modifiedVersion && hunks == other.hunks

  override fun hashCode(): Int =
    31 * (31 * originalVersion.hashCode() + modifiedVersion.hashCode()) + hunks.hashCode()

  override fun toString(): String =
    "DocumentDiff(originalVersion=$originalVersion, modifiedVersion=$modifiedVersion, hunks=$hunks)"
}

interface DiffProvider {
  suspend fun compare(original: DocumentId, modified: DocumentId): DocumentDiff
}

enum class DecorationKind {
  DIAGNOSTIC,
  SEARCH_MATCH,
  CURRENT_SEARCH_MATCH,
  DIFF_INSERT,
  DIFF_DELETE,
  DIFF_MODIFY,
  BREAKPOINT,
  EXECUTION_LINE,
  COVERAGE,
  SEMANTIC,
  INLAY_HINT,
  CODE_LENS,
  CUSTOM,
}

/**
 * Version-bound visual annotation. Metadata is an insertion-ordered immutable snapshot.
 * [id] must be stable and non-blank within the provider's decoration namespace.
 */
class EditorDecoration(
  val id: String,
  val kind: DecorationKind,
  val range: TextRange,
  val documentVersion: DocumentVersion,
  val priority: Int = 0,
  val label: String? = null,
  metadata: Map<String, String> = emptyMap(),
) {
  val metadata: Map<String, String> = immutableFeatureMap(metadata)

  init {
    require(id.isNotBlank()) { "Decoration id must not be blank" }
    require(this.metadata.keys.all(String::isNotBlank)) { "Decoration metadata keys must not be blank" }
  }

  operator fun component1(): String = id
  operator fun component2(): DecorationKind = kind
  operator fun component3(): TextRange = range
  operator fun component4(): DocumentVersion = documentVersion
  operator fun component5(): Int = priority
  operator fun component6(): String? = label
  operator fun component7(): Map<String, String> = metadata

  fun copy(
    id: String = this.id,
    kind: DecorationKind = this.kind,
    range: TextRange = this.range,
    documentVersion: DocumentVersion = this.documentVersion,
    priority: Int = this.priority,
    label: String? = this.label,
    metadata: Map<String, String> = this.metadata,
  ): EditorDecoration = EditorDecoration(id, kind, range, documentVersion, priority, label, metadata)

  override fun equals(other: Any?): Boolean =
    other is EditorDecoration && id == other.id && kind == other.kind && range == other.range &&
      documentVersion == other.documentVersion && priority == other.priority &&
      label == other.label && metadata == other.metadata

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + kind.hashCode()
    result = 31 * result + range.hashCode()
    result = 31 * result + documentVersion.hashCode()
    result = 31 * result + priority
    result = 31 * result + (label?.hashCode() ?: 0)
    result = 31 * result + metadata.hashCode()
    return result
  }

  override fun toString(): String =
    "EditorDecoration(id=$id, kind=$kind, range=$range, documentVersion=$documentVersion, priority=$priority, label=$label, metadata=$metadata)"
}

interface DecorationProvider {
  suspend fun decorations(range: TextRange, version: DocumentVersion): List<EditorDecoration>
}

data class FoldRegion(
  val id: String,
  val range: TextRange,
  val placeholder: String = "…",
  val isCollapsed: Boolean = false,
  val kind: String? = null,
) {
  init {
    require(id.isNotBlank()) { "Fold region id must not be blank" }
    require(placeholder.isNotEmpty()) { "Fold placeholder must not be empty" }
    require(kind == null || kind.isNotBlank()) { "Fold kind must not be blank when provided" }
  }
}

interface FoldingProvider {
  suspend fun computeFoldRegions(version: DocumentVersion): List<FoldRegion>
}

data class NavigationTarget(
  val documentId: DocumentId,
  val range: TextRange,
  val label: String? = null,
  val detail: String? = null,
)

interface CodeNavigationProvider {
  suspend fun definition(offset: TextOffset, version: DocumentVersion): List<NavigationTarget>
  suspend fun declaration(offset: TextOffset, version: DocumentVersion): List<NavigationTarget>
  suspend fun references(offset: TextOffset, version: DocumentVersion, includeDeclaration: Boolean = true): List<NavigationTarget>
  suspend fun implementations(offset: TextOffset, version: DocumentVersion): List<NavigationTarget>
  suspend fun workspaceSymbols(query: String, version: DocumentVersion, limit: Int = 100): List<NavigationTarget>
}

data class WorkspaceEdit(
  val expectedVersions: Map<DocumentId, DocumentVersion>,
  val edits: Map<DocumentId, List<RangeReplacement>>,
  val title: String,
  val resourceOperations: List<WorkspaceResourceOperation> = emptyList(),
  val annotationDescriptions: Map<String, String> = emptyMap(),
)

sealed interface WorkspaceResourceOperation {
  data class CreateFile(
    val uri: String,
    val overwrite: Boolean = false,
    val ignoreIfExists: Boolean = false,
  ) : WorkspaceResourceOperation

  data class RenameFile(
    val oldUri: String,
    val newUri: String,
    val overwrite: Boolean = false,
    val ignoreIfExists: Boolean = false,
  ) : WorkspaceResourceOperation

  data class DeleteFile(
    val uri: String,
    val recursive: Boolean = false,
    val ignoreIfNotExists: Boolean = false,
  ) : WorkspaceResourceOperation
}

data class WorkspaceEditPreview(
  val title: String,
  val affectedDocuments: Set<DocumentId>,
  val affectedResources: Set<String>,
  val changeCount: Int,
  val warnings: List<String> = emptyList(),
)

sealed interface WorkspaceEditApplyResult {
  data class Applied(val resultingVersions: Map<DocumentId, DocumentVersion>) : WorkspaceEditApplyResult
  data class VersionConflict(
    val conflicts: Map<DocumentId, Pair<DocumentVersion, DocumentVersion>>,
  ) : WorkspaceEditApplyResult
  data class Rejected(val reason: String) : WorkspaceEditApplyResult
  data class Failed(val cause: Throwable, val rollbackCompleted: Boolean) : WorkspaceEditApplyResult
}

/**
 * Applies a multi-document/resource edit as one workspace transaction. Implementations must lock
 * affected documents in stable DocumentId order, validate every expected version before mutation,
 * stage resource operations, and publish document-change events only after commit. On failure,
 * all staged mutations must be rolled back before returning Failed.
 */
interface WorkspaceEditApplier {
  suspend fun preview(edit: WorkspaceEdit): WorkspaceEditPreview
  suspend fun apply(edit: WorkspaceEdit): WorkspaceEditApplyResult
}

data class RangeReplacement(
  val range: TextRange,
  val replacement: String,
)

data class RefactoringPreview(
  val title: String,
  val affectedDocuments: Set<DocumentId>,
  val edit: WorkspaceEdit,
  val warnings: List<String> = emptyList(),
  val confidence: Float? = null,
)

interface RefactoringProvider {
  suspend fun previewRename(offset: TextOffset, newName: String, version: DocumentVersion): RefactoringPreview?
  suspend fun previewExtract(offsets: TextRange, name: String, version: DocumentVersion): RefactoringPreview?
  suspend fun previewOrganizeImports(version: DocumentVersion): RefactoringPreview?
  suspend fun apply(preview: RefactoringPreview): Boolean
}

data class SnippetVariable(
  val name: String,
  val defaultValue: String? = null,
  val choices: List<String> = emptyList(),
)

data class SnippetDefinition(
  val id: String,
  val name: String,
  val prefix: String,
  val body: String,
  val description: String? = null,
  val languageIds: Set<String> = emptySet(),
  val variables: List<SnippetVariable> = emptyList(),
)

interface SnippetProvider {
  fun snippets(languageId: String): List<SnippetDefinition>
}

data class KeyBinding(
  val commandId: String,
  val key: String,
  val modifiers: Set<KeyModifier> = emptySet(),
  val whenExpression: String? = null,
)

enum class KeyModifier { CTRL, ALT, SHIFT, META, FUNCTION }

interface KeymapProvider {
  fun bindings(): List<KeyBinding>
}

data class InlayHint(
  val offset: TextOffset,
  val label: String,
  val kind: String? = null,
  val tooltip: String? = null,
)

interface InlayHintProvider {
  suspend fun hints(range: TextRange, version: DocumentVersion): List<InlayHint>
}

data class CodeLens(
  val range: TextRange,
  val title: String,
  val commandId: String? = null,
  val arguments: List<String> = emptyList(),
)

interface CodeLensProvider {
  suspend fun lenses(version: DocumentVersion): List<CodeLens>
}

private fun <T> immutableFeatureList(values: List<T>): List<T> =
  Collections.unmodifiableList(ArrayList(values))

private fun immutableFeatureMap(values: Map<String, String>): Map<String, String> =
  Collections.unmodifiableMap(LinkedHashMap(values))
