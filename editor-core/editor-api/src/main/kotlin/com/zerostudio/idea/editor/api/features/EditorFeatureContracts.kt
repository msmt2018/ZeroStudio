package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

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
