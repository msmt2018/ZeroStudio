package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashMap
import java.util.LinkedHashSet

private fun <K, V> immutableMap(values: Map<K, V>): Map<K, V> =
  Collections.unmodifiableMap(LinkedHashMap(values))

private fun <T> immutableList(values: List<T>): List<T> =
  Collections.unmodifiableList(values.toList())

private fun <T> immutableSet(values: Set<T>): Set<T> =
  Collections.unmodifiableSet(LinkedHashSet(values))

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

data class SearchMatch(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val range: TextRange,
  val matchedText: String? = null,
  val captures: List<TextRange> = emptyList(),
)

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

data class DocumentDiff(
  val originalVersion: DocumentVersion,
  val modifiedVersion: DocumentVersion,
  val hunks: List<DiffHunk>,
)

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

data class EditorDecoration(
  val id: String,
  val kind: DecorationKind,
  val range: TextRange,
  val documentVersion: DocumentVersion,
  val priority: Int = 0,
  val label: String? = null,
  val metadata: Map<String, String> = emptyMap(),
)

interface DecorationProvider {
  suspend fun decorations(range: TextRange, version: DocumentVersion): List<EditorDecoration>
}

data class FoldRegion(
  val id: String,
  val range: TextRange,
  val placeholder: String = "…",
  val isCollapsed: Boolean = false,
  val kind: String? = null,
)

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

/**
 * Version-guarded atomic workspace edit.
 *
 * The document version map, per-document replacement lists, resource operation list and
 * annotation map are copied at construction and exposed as unmodifiable snapshots. Callers
 * cannot mutate an already prepared edit by retaining and changing any input collection.
 *
 * [expectedVersions] must include every document key present in [edits]. Additional entries are
 * permitted to support provider-specific read dependencies. Atomic validation, locking, resource
 * staging and rollback are performed by [WorkspaceEditApplier], not by this value object.
 */
class WorkspaceEdit(
  expectedVersions: Map<DocumentId, DocumentVersion>,
  edits: Map<DocumentId, List<RangeReplacement>>,
  val title: String,
  resourceOperations: List<WorkspaceResourceOperation> = emptyList(),
  annotationDescriptions: Map<String, String> = emptyMap(),
) {
  val expectedVersions: Map<DocumentId, DocumentVersion> = immutableMap(expectedVersions)
  val edits: Map<DocumentId, List<RangeReplacement>> = immutableMap(
    edits.mapValuesTo(LinkedHashMap()) { (_, replacements) -> immutableList(replacements) },
  )
  val resourceOperations: List<WorkspaceResourceOperation> = immutableList(resourceOperations)
  val annotationDescriptions: Map<String, String> = immutableMap(annotationDescriptions)

  init {
    require(title.isNotBlank()) { "Workspace edit title must not be blank" }
    require(this.expectedVersions.keys.containsAll(this.edits.keys)) {
      "expectedVersions must include every document modified by edits"
    }
    require(this.annotationDescriptions.keys.none { it.isBlank() }) {
      "Workspace edit annotation IDs must not be blank"
    }
    require(this.annotationDescriptions.values.none { it.isBlank() }) {
      "Workspace edit annotation descriptions must not be blank"
    }
    this.resourceOperations.forEach { operation ->
      when (operation) {
        is WorkspaceResourceOperation.CreateFile ->
          require(operation.uri.isNotBlank()) { "CreateFile URI must not be blank" }
        is WorkspaceResourceOperation.RenameFile -> {
          require(operation.oldUri.isNotBlank()) { "RenameFile old URI must not be blank" }
          require(operation.newUri.isNotBlank()) { "RenameFile new URI must not be blank" }
          require(operation.oldUri != operation.newUri) { "RenameFile URIs must differ" }
        }
        is WorkspaceResourceOperation.DeleteFile ->
          require(operation.uri.isNotBlank()) { "DeleteFile URI must not be blank" }
      }
    }
  }

  operator fun component1(): Map<DocumentId, DocumentVersion> = expectedVersions
  operator fun component2(): Map<DocumentId, List<RangeReplacement>> = edits
  operator fun component3(): String = title
  operator fun component4(): List<WorkspaceResourceOperation> = resourceOperations
  operator fun component5(): Map<String, String> = annotationDescriptions

  fun copy(
    expectedVersions: Map<DocumentId, DocumentVersion> = this.expectedVersions,
    edits: Map<DocumentId, List<RangeReplacement>> = this.edits,
    title: String = this.title,
    resourceOperations: List<WorkspaceResourceOperation> = this.resourceOperations,
    annotationDescriptions: Map<String, String> = this.annotationDescriptions,
  ): WorkspaceEdit = WorkspaceEdit(expectedVersions, edits, title, resourceOperations, annotationDescriptions)

  override fun equals(other: Any?): Boolean =
    other is WorkspaceEdit && expectedVersions == other.expectedVersions && edits == other.edits &&
      title == other.title && resourceOperations == other.resourceOperations &&
      annotationDescriptions == other.annotationDescriptions

  override fun hashCode(): Int {
    var result = expectedVersions.hashCode()
    result = 31 * result + edits.hashCode()
    result = 31 * result + title.hashCode()
    result = 31 * result + resourceOperations.hashCode()
    result = 31 * result + annotationDescriptions.hashCode()
    return result
  }

  override fun toString(): String =
    "WorkspaceEdit(expectedVersions=$expectedVersions, edits=$edits, title=$title, " +
      "resourceOperations=$resourceOperations, annotationDescriptions=$annotationDescriptions)"
}
sealed interface WorkspaceResourceOperation {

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

/**
 * Immutable preview summary produced before applying a workspace edit.
 *
 * Affected document/resource sets and warning strings are captured as stable snapshots. Counts
 * represent provider-reported changes; this type does not apply or validate the underlying edit.
 */
class WorkspaceEditPreview(
  val title: String,
  affectedDocuments: Set<DocumentId>,
  affectedResources: Set<String>,
  val changeCount: Int,
  warnings: List<String> = emptyList(),
) {
  val affectedDocuments: Set<DocumentId> = immutableSet(affectedDocuments)
  val affectedResources: Set<String> = immutableSet(affectedResources)
  val warnings: List<String> = immutableList(warnings)

  init {
    require(title.isNotBlank()) { "Workspace edit preview title must not be blank" }
    require(changeCount >= 0) { "changeCount must be non-negative" }
    require(this.affectedResources.none { it.isBlank() }) { "Affected resource identifiers must not be blank" }
  }

  operator fun component1(): String = title
  operator fun component2(): Set<DocumentId> = affectedDocuments
  operator fun component3(): Set<String> = affectedResources
  operator fun component4(): Int = changeCount
  operator fun component5(): List<String> = warnings

  fun copy(
    title: String = this.title,
    affectedDocuments: Set<DocumentId> = this.affectedDocuments,
    affectedResources: Set<String> = this.affectedResources,
    changeCount: Int = this.changeCount,
    warnings: List<String> = this.warnings,
  ): WorkspaceEditPreview = WorkspaceEditPreview(title, affectedDocuments, affectedResources, changeCount, warnings)

  override fun equals(other: Any?): Boolean =
    other is WorkspaceEditPreview && title == other.title && affectedDocuments == other.affectedDocuments &&
      affectedResources == other.affectedResources && changeCount == other.changeCount && warnings == other.warnings

  override fun hashCode(): Int {
    var result = title.hashCode()
    result = 31 * result + affectedDocuments.hashCode()
    result = 31 * result + affectedResources.hashCode()
    result = 31 * result + changeCount
    result = 31 * result + warnings.hashCode()
    return result
  }

  override fun toString(): String =
    "WorkspaceEditPreview(title=$title, affectedDocuments=$affectedDocuments, " +
      "affectedResources=$affectedResources, changeCount=$changeCount, warnings=$warnings)"
}
sealed interface WorkspaceEditApplyResult {

sealed interface WorkspaceEditApplyResult {
  class Applied(resultingVersions: Map<DocumentId, DocumentVersion>) : WorkspaceEditApplyResult {
    val resultingVersions: Map<DocumentId, DocumentVersion> = immutableMap(resultingVersions)

    operator fun component1(): Map<DocumentId, DocumentVersion> = resultingVersions
    fun copy(resultingVersions: Map<DocumentId, DocumentVersion> = this.resultingVersions): Applied =
      Applied(resultingVersions)
    override fun equals(other: Any?): Boolean = other is Applied && resultingVersions == other.resultingVersions
    override fun hashCode(): Int = resultingVersions.hashCode()
    override fun toString(): String = "Applied(resultingVersions=$resultingVersions)"
  }
  class VersionConflict(
    conflicts: Map<DocumentId, Pair<DocumentVersion, DocumentVersion>>,
  ) : WorkspaceEditApplyResult {
    val conflicts: Map<DocumentId, Pair<DocumentVersion, DocumentVersion>> = immutableMap(conflicts)

    operator fun component1(): Map<DocumentId, Pair<DocumentVersion, DocumentVersion>> = conflicts
    fun copy(
      conflicts: Map<DocumentId, Pair<DocumentVersion, DocumentVersion>> = this.conflicts,
    ): VersionConflict = VersionConflict(conflicts)
    override fun equals(other: Any?): Boolean = other is VersionConflict && conflicts == other.conflicts
    override fun hashCode(): Int = conflicts.hashCode()
    override fun toString(): String = "VersionConflict(conflicts=$conflicts)"
  }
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

/**
 * Version-bound refactoring preview. The affected-document set and warnings are immutable
 * snapshots; the nested WorkspaceEdit already owns defensive snapshots of all edit collections.
 */
class RefactoringPreview(
  val title: String,
  affectedDocuments: Set<DocumentId>,
  val edit: WorkspaceEdit,
  warnings: List<String> = emptyList(),
  val confidence: Float? = null,
) {
  val affectedDocuments: Set<DocumentId> = immutableSet(affectedDocuments)
  val warnings: List<String> = immutableList(warnings)

  init {
    require(title.isNotBlank()) { "Refactoring preview title must not be blank" }
    require(this.affectedDocuments.containsAll(edit.edits.keys)) {
      "affectedDocuments must include every document modified by the preview edit"
    }
    require(confidence == null || confidence.isFinite() && confidence in 0f..1f) {
      "confidence must be finite and in the range 0..1"
    }
  }

  operator fun component1(): String = title
  operator fun component2(): Set<DocumentId> = affectedDocuments
  operator fun component3(): WorkspaceEdit = edit
  operator fun component4(): List<String> = warnings
  operator fun component5(): Float? = confidence

  fun copy(
    title: String = this.title,
    affectedDocuments: Set<DocumentId> = this.affectedDocuments,
    edit: WorkspaceEdit = this.edit,
    warnings: List<String> = this.warnings,
    confidence: Float? = this.confidence,
  ): RefactoringPreview = RefactoringPreview(title, affectedDocuments, edit, warnings, confidence)

  override fun equals(other: Any?): Boolean =
    other is RefactoringPreview && title == other.title && affectedDocuments == other.affectedDocuments &&
      edit == other.edit && warnings == other.warnings && confidence == other.confidence

  override fun hashCode(): Int {
    var result = title.hashCode()
    result = 31 * result + affectedDocuments.hashCode()
    result = 31 * result + edit.hashCode()
    result = 31 * result + warnings.hashCode()
    result = 31 * result + (confidence?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "RefactoringPreview(title=$title, affectedDocuments=$affectedDocuments, edit=$edit, " +
      "warnings=$warnings, confidence=$confidence)"
}
interface RefactoringProvider {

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
