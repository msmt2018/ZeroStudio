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

enum class FoldRegionSource {
  SYNTAX_TREE,
  INDENTATION,
  REGION_MARKER,
  LANGUAGE_SERVER,
  USER,
}

/**
 * A version-independent fold candidate. The range is expressed in canonical UTF-8 byte offsets.
 *
 * [id] must remain stable while the logical region survives edits so the UI can retain the user's
 * collapsed/expanded choice. Providers must not encode transient UI state in this value.
 */
data class FoldRegion(
  val id: String,
  val range: TextRange,
  val placeholder: String = "…",
  val source: FoldRegionSource = FoldRegionSource.SYNTAX_TREE,
  val parentId: String? = null,
  val collapsedByDefault: Boolean = false,
  val kind: String? = null,
) {
  init {
    require(id.isNotBlank()) { "Fold region id must not be blank" }
    require(!range.isEmpty) { "Fold region range must not be empty" }
    require(placeholder.isNotEmpty()) { "Fold placeholder must not be empty" }
    require(parentId == null || parentId.isNotBlank()) { "Parent id must not be blank" }
    require(parentId != id) { "A fold region cannot be its own parent" }
    require(kind == null || kind.isNotBlank()) { "Fold region kind must not be blank" }
  }
}

/**
 * Immutable, version-bound fold candidates produced by one provider computation.
 *
 * Regions are canonicalized by ascending start offset and descending end offset. Nested regions
 * are valid; crossing ranges and duplicate IDs are rejected because neither can be represented
 * deterministically by a gutter/viewport fold tree.
 *
 * When [computedRange] is non-null, [isComplete] describes completeness only for that requested
 * range. Returned regions retain their full document ranges and are never clipped to the request.
 */
class FoldingSnapshot(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  regions: List<FoldRegion>,
  val computedRange: TextRange? = null,
  val isComplete: Boolean = true,
) {
  val regions: List<FoldRegion> = java.util.Collections.unmodifiableList(
    regions.sortedWith(compareBy<FoldRegion>({ it.range.start.byteOffset }, { -it.range.end.byteOffset })),
  )

  private val regionsById: Map<String, FoldRegion> = this.regions.associateBy(FoldRegion::id)

  init {
    require(isComplete || computedRange != null) {
      "A partial folding snapshot must identify the range it covers"
    }
    require(regionsById.size == this.regions.size) { "Fold region ids must be unique" }
    if (computedRange != null) {
      require(!computedRange.isEmpty) { "Computed fold range must not be empty" }
      require(this.regions.all {
        it.range.start.byteOffset < computedRange.end.byteOffset &&
          computedRange.start.byteOffset < it.range.end.byteOffset
      }) {
        "Every returned fold region must intersect the computed range"
      }
    }

    val ancestors = ArrayDeque<FoldRegion>()
    for (region in this.regions) {
      while (ancestors.isNotEmpty() &&
        region.range.start.byteOffset >= ancestors.last().range.end.byteOffset
      ) {
        ancestors.removeLast()
      }
      if (ancestors.isNotEmpty()) {
        val parent = ancestors.last()
        require(region.range.end.byteOffset <= parent.range.end.byteOffset) {
          "Fold regions must be nested or disjoint; crossing ranges are invalid"
        }
        require(region.range != parent.range) { "Duplicate fold ranges are invalid" }
      }
      ancestors.addLast(region)
    }

    for (region in this.regions) {
      val parentId = region.parentId ?: continue
      val parent = regionsById[parentId]
        ?: throw IllegalArgumentException("Unknown fold parent '" + parentId + "' for '" + region.id + "'")
      require(
        parent.range.start.byteOffset <= region.range.start.byteOffset &&
          region.range.end.byteOffset <= parent.range.end.byteOffset
      ) {
        "Fold parent '" + parentId + "' must contain child '" + region.id + "'"
      }
      require(parent.range != region.range) { "Fold parent and child ranges must differ" }
    }
  }

  fun region(id: String): FoldRegion? = regionsById[id]

  override fun equals(other: Any?): Boolean =
    other is FoldingSnapshot &&
      documentId == other.documentId &&
      documentVersion == other.documentVersion &&
      regions == other.regions &&
      computedRange == other.computedRange &&
      isComplete == other.isComplete

  override fun hashCode(): Int {
    var result = documentId.hashCode()
    result = 31 * result + documentVersion.hashCode()
    result = 31 * result + regions.hashCode()
    result = 31 * result + (computedRange?.hashCode() ?: 0)
    result = 31 * result + isComplete.hashCode()
    return result
  }

  override fun toString(): String =
    "FoldingSnapshot(documentId=" + documentId + ", documentVersion=" + documentVersion +
      ", regions=" + regions + ", computedRange=" + computedRange + ", isComplete=" + isComplete + ")"
}

/**
 * User-owned collapse state, kept separate from provider-owned syntax ranges.
 *
 * The state is pinned to a document version. Reconcile it against a newer snapshot after a provider
 * refresh; range-scoped snapshots preserve IDs until a complete document snapshot is available.
 */
class FoldingState(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  collapsedRegionIds: Set<String> = emptySet(),
) {
  val collapsedRegionIds: Set<String> = java.util.Collections.unmodifiableSet(
    LinkedHashSet(collapsedRegionIds),
  )

  init {
    require(this.collapsedRegionIds.none { it.isBlank() }) {
      "Collapsed region ids must not be blank"
    }
  }

  fun isCollapsed(regionId: String): Boolean = regionId in collapsedRegionIds

  fun setCollapsed(snapshot: FoldingSnapshot, regionId: String, collapsed: Boolean): FoldingState {
    require(snapshot.documentId == documentId && snapshot.documentVersion == documentVersion) {
      "Fold state and snapshot must refer to the same document version"
    }
    require(snapshot.region(regionId) != null) { "Unknown fold region '" + regionId + "'" }
    val updated = LinkedHashSet(collapsedRegionIds)
    if (collapsed) updated.add(regionId) else updated.remove(regionId)
    return FoldingState(documentId, documentVersion, updated)
  }

  fun reconcile(snapshot: FoldingSnapshot): FoldingState {
    require(snapshot.documentId == documentId) { "Cannot reconcile fold state across documents" }
    val retained = if (snapshot.isComplete && snapshot.computedRange == null) {
      collapsedRegionIds.filterTo(LinkedHashSet()) { snapshot.region(it) != null }
    } else {
      // A complete range-scoped result is still partial with respect to the whole document.
      LinkedHashSet(collapsedRegionIds)
    }
    return FoldingState(snapshot.documentId, snapshot.documentVersion, retained)
  }

  override fun equals(other: Any?): Boolean =
    other is FoldingState &&
      documentId == other.documentId &&
      documentVersion == other.documentVersion &&
      collapsedRegionIds == other.collapsedRegionIds

  override fun hashCode(): Int =
    31 * (31 * documentId.hashCode() + documentVersion.hashCode()) + collapsedRegionIds.hashCode()

  override fun toString(): String =
    "FoldingState(documentId=" + documentId + ", documentVersion=" + documentVersion +
      ", collapsedRegionIds=" + collapsedRegionIds + ")"

  companion object {
    fun initial(snapshot: FoldingSnapshot): FoldingState = FoldingState(
      snapshot.documentId,
      snapshot.documentVersion,
      snapshot.regions.filter { it.collapsedByDefault }.mapTo(LinkedHashSet(), FoldRegion::id),
    )
  }
}

interface FoldingProvider {
  /**
   * Computes fold candidates for [documentId] at exactly [version].
   *
   * [range] is an optional demand hint for viewport-driven/incremental providers. A provider must
   * return complete, un-clipped regions intersecting that range and mark the resulting snapshot
   * as range-scoped. Implementations must reject or cancel stale document versions.
   */
  suspend fun computeFoldRegions(
    documentId: DocumentId,
    version: DocumentVersion,
    range: TextRange? = null,
  ): FoldingSnapshot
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
