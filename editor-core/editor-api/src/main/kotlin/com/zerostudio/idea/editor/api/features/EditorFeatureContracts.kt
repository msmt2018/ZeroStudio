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
  val expectedVersions: Map<DocumentId, DocumentVersion> = immutableFeatureMap(expectedVersions)
  val edits: Map<DocumentId, List<RangeReplacement>> = immutableFeatureMap(
    edits.mapValuesTo(LinkedHashMap()) { (_, replacements) -> immutableFeatureList(replacements) },
  )
  val resourceOperations: List<WorkspaceResourceOperation> = immutableFeatureList(resourceOperations)
  val annotationDescriptions: Map<String, String> = immutableFeatureMap(annotationDescriptions)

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
  val affectedDocuments: Set<DocumentId> = immutableFeatureSet(affectedDocuments)
  val affectedResources: Set<String> = immutableFeatureSet(affectedResources)
  val warnings: List<String> = immutableFeatureList(warnings)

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
  class Applied(resultingVersions: Map<DocumentId, DocumentVersion>) : WorkspaceEditApplyResult {
    val resultingVersions: Map<DocumentId, DocumentVersion> = immutableFeatureMap(resultingVersions)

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
    val conflicts: Map<DocumentId, Pair<DocumentVersion, DocumentVersion>> = immutableFeatureMap(conflicts)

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
  val affectedDocuments: Set<DocumentId> = immutableFeatureSet(affectedDocuments)
  val warnings: List<String> = immutableFeatureList(warnings)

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
  suspend fun previewRename(offset: TextOffset, newName: String, version: DocumentVersion): RefactoringPreview?
  suspend fun previewExtract(offsets: TextRange, name: String, version: DocumentVersion): RefactoringPreview?
  suspend fun previewOrganizeImports(version: DocumentVersion): RefactoringPreview?
  suspend fun apply(preview: RefactoringPreview): Boolean
}

/**
 * One named placeholder in a [SnippetDefinition].
 *
 * Choice order is significant for presentation and is retained in an immutable snapshot.
 * Variable names are unique within one snippet definition.
 */
class SnippetVariable(
  val name: String,
  val defaultValue: String? = null,
  choices: List<String> = emptyList(),
) {
  val choices: List<String> = immutableFeatureList(choices)

  init {
    require(name.isNotBlank()) { "Snippet variable name must not be blank" }
    require(this.choices.all(String::isNotBlank)) { "Snippet variable choices must not be blank" }
    require(this.choices.distinct().size == this.choices.size) { "Snippet variable choices must be unique" }
  }

  operator fun component1(): String = name
  operator fun component2(): String? = defaultValue
  operator fun component3(): List<String> = choices

  fun copy(
    name: String = this.name,
    defaultValue: String? = this.defaultValue,
    choices: List<String> = this.choices,
  ): SnippetVariable = SnippetVariable(name, defaultValue, choices)

  override fun equals(other: Any?): Boolean =
    other is SnippetVariable && name == other.name &&
      defaultValue == other.defaultValue && choices == other.choices

  override fun hashCode(): Int =
    31 * (31 * name.hashCode() + (defaultValue?.hashCode() ?: 0)) + choices.hashCode()

  override fun toString(): String =
    "SnippetVariable(name=$name, defaultValue=$defaultValue, choices=$choices)"
}

/**
 * A reusable snippet definition. [languageIds] and [variables] are insertion-ordered immutable
 * snapshots. IDs and prefixes are stable lookup keys; the body is insertion text and is retained
 * verbatim, including whitespace and line endings.
 */
class SnippetDefinition(
  val id: String,
  val name: String,
  val prefix: String,
  val body: String,
  val description: String? = null,
  languageIds: Set<String> = emptySet(),
  variables: List<SnippetVariable> = emptyList(),
) {
  val languageIds: Set<String> = immutableFeatureSet(languageIds)
  val variables: List<SnippetVariable> = immutableFeatureList(variables)

  init {
    require(id.isNotBlank()) { "Snippet id must not be blank" }
    require(name.isNotBlank()) { "Snippet name must not be blank" }
    require(prefix.isNotBlank()) { "Snippet prefix must not be blank" }
    require(this.languageIds.all(String::isNotBlank)) { "Snippet language IDs must not be blank" }
    require(this.variables.map(SnippetVariable::name).distinct().size == this.variables.size) {
      "Snippet variable names must be unique within a definition"
    }
  }

  operator fun component1(): String = id
  operator fun component2(): String = name
  operator fun component3(): String = prefix
  operator fun component4(): String = body
  operator fun component5(): String? = description
  operator fun component6(): Set<String> = languageIds
  operator fun component7(): List<SnippetVariable> = variables

  fun copy(
    id: String = this.id,
    name: String = this.name,
    prefix: String = this.prefix,
    body: String = this.body,
    description: String? = this.description,
    languageIds: Set<String> = this.languageIds,
    variables: List<SnippetVariable> = this.variables,
  ): SnippetDefinition =
    SnippetDefinition(id, name, prefix, body, description, languageIds, variables)

  override fun equals(other: Any?): Boolean =
    other is SnippetDefinition && id == other.id && name == other.name &&
      prefix == other.prefix && body == other.body && description == other.description &&
      languageIds == other.languageIds && variables == other.variables

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + name.hashCode()
    result = 31 * result + prefix.hashCode()
    result = 31 * result + body.hashCode()
    result = 31 * result + (description?.hashCode() ?: 0)
    result = 31 * result + languageIds.hashCode()
    result = 31 * result + variables.hashCode()
    return result
  }

  override fun toString(): String =
    "SnippetDefinition(id=$id, name=$name, prefix=$prefix, body=$body, description=$description, languageIds=$languageIds, variables=$variables)"
}

/**
 * Supplies a stable snapshot of snippets for [languageId]. Implementations must not return a
 * collection that changes after this call; each returned definition owns its own immutable data.
 */
interface SnippetProvider {
  fun snippets(languageId: String): List<SnippetDefinition>
}

/**
 * One key-to-command binding. [modifiers] is an immutable snapshot; modifier ordering has no
 * semantic meaning because it is a set. [whenExpression] is retained verbatim for host evaluation.
 */
class KeyBinding(
  val commandId: String,
  val key: String,
  modifiers: Set<KeyModifier> = emptySet(),
  val whenExpression: String? = null,
) {
  val modifiers: Set<KeyModifier> = immutableFeatureSet(modifiers)

  init {
    require(commandId.isNotBlank()) { "Key binding command ID must not be blank" }
    require(key.isNotBlank()) { "Key binding key must not be blank" }
    require(whenExpression == null || whenExpression.isNotBlank()) {
      "Key binding condition must not be blank when provided"
    }
  }

  operator fun component1(): String = commandId
  operator fun component2(): String = key
  operator fun component3(): Set<KeyModifier> = modifiers
  operator fun component4(): String? = whenExpression

  fun copy(
    commandId: String = this.commandId,
    key: String = this.key,
    modifiers: Set<KeyModifier> = this.modifiers,
    whenExpression: String? = this.whenExpression,
  ): KeyBinding = KeyBinding(commandId, key, modifiers, whenExpression)

  override fun equals(other: Any?): Boolean =
    other is KeyBinding && commandId == other.commandId && key == other.key &&
      modifiers == other.modifiers && whenExpression == other.whenExpression

  override fun hashCode(): Int {
    var result = commandId.hashCode()
    result = 31 * result + key.hashCode()
    result = 31 * result + modifiers.hashCode()
    result = 31 * result + (whenExpression?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "KeyBinding(commandId=$commandId, key=$key, modifiers=$modifiers, whenExpression=$whenExpression)"
}

enum class KeyModifier { CTRL, ALT, SHIFT, META, FUNCTION }

/**
 * Supplies a stable binding snapshot. Implementations define conflict resolution when multiple
 * bindings match the same key and condition; this API preserves provider order.
 */
interface KeymapProvider {
  fun bindings(): List<KeyBinding>
}

/**
 * Inline semantic hint at a global UTF-8 byte [offset].
 *
 * The hint is scoped to the exact [DocumentVersion] supplied to [InlayHintProvider.hints]; the
 * provider is document-scoped, so the document identity is implicit in that provider instance.
 * Consumers must discard the result after the document version changes.
 */
data class InlayHint(
  val offset: TextOffset,
  val label: String,
  val kind: String? = null,
  val tooltip: String? = null,
) {
  init {
    require(label.isNotBlank()) { "Inlay hint label must not be blank" }
    require(kind == null || kind.isNotBlank()) { "Inlay hint kind must not be blank when provided" }
  }
}

interface InlayHintProvider {
  /**
   * Returns hints for [range] in the exact requested [version]. Returned hints must be ordered by
   * offset, lie within the requested range (inclusive at its end for zero-width anchors), and must
   * not be reused for a later document version.
   */
  suspend fun hints(range: TextRange, version: DocumentVersion): List<InlayHint>
}

/**
 * A version-scoped command annotation over [range]. [arguments] is an immutable ordered snapshot;
 * argument strings are opaque command payloads and are not interpreted by editor-api.
 */
class CodeLens(
  val range: TextRange,
  val title: String,
  val commandId: String? = null,
  arguments: List<String> = emptyList(),
) {
  val arguments: List<String> = immutableFeatureList(arguments)

  init {
    require(title.isNotBlank()) { "Code lens title must not be blank" }
    require(commandId == null || commandId.isNotBlank()) {
      "Code lens command ID must not be blank when provided"
    }
  }

  operator fun component1(): TextRange = range
  operator fun component2(): String = title
  operator fun component3(): String? = commandId
  operator fun component4(): List<String> = arguments

  fun copy(
    range: TextRange = this.range,
    title: String = this.title,
    commandId: String? = this.commandId,
    arguments: List<String> = this.arguments,
  ): CodeLens = CodeLens(range, title, commandId, arguments)

  override fun equals(other: Any?): Boolean =
    other is CodeLens && range == other.range && title == other.title &&
      commandId == other.commandId && arguments == other.arguments

  override fun hashCode(): Int {
    var result = range.hashCode()
    result = 31 * result + title.hashCode()
    result = 31 * result + (commandId?.hashCode() ?: 0)
    result = 31 * result + arguments.hashCode()
    return result
  }

  override fun toString(): String =
    "CodeLens(range=$range, title=$title, commandId=$commandId, arguments=$arguments)"
}

/**
 * Returns code lenses for the exact requested document version. Results are ordered by range
 * start; consumers must discard them when the document version changes.
 */
interface CodeLensProvider {
  suspend fun lenses(version: DocumentVersion): List<CodeLens>
}

private fun <T> immutableFeatureList(values: List<T>): List<T> =
  Collections.unmodifiableList(ArrayList(values))

private fun <K, V> immutableFeatureMap(values: Map<K, V>): Map<K, V> =
  Collections.unmodifiableMap(LinkedHashMap(values))

private fun <T> immutableFeatureSet(values: Set<T>): Set<T> =
  Collections.unmodifiableSet(LinkedHashSet(values))
