package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorFeatureContractsTest {
  private val firstDocument = DocumentId("document:first")
  private val secondDocument = DocumentId("document:second")
  private val range = TextRange(TextOffset(4), TextOffset(9))

  @Test
  fun workspaceEditOwnsDeepImmutableSnapshotsAndRetainsValueSemantics() {
    val versions = linkedMapOf(firstDocument to DocumentVersion(3))
    val replacements = mutableListOf(RangeReplacement(range, "updated"))
    val edits = linkedMapOf(firstDocument to replacements)
    val resources = mutableListOf<WorkspaceResourceOperation>(
      WorkspaceResourceOperation.CreateFile("file:///created.kt"),
    )
    val annotations = linkedMapOf("change" to "Rename symbol")

    val edit = WorkspaceEdit(versions, edits, "Rename", resources, annotations)

    versions[secondDocument] = DocumentVersion(7)
    replacements.clear()
    edits.clear()
    resources.clear()
    annotations.clear()

    assertEquals(mapOf(firstDocument to DocumentVersion(3)), edit.expectedVersions)
    assertEquals(listOf(RangeReplacement(range, "updated")), edit.edits[firstDocument])
    assertEquals(1, edit.resourceOperations.size)
    assertEquals(mapOf("change" to "Rename symbol"), edit.annotationDescriptions)

    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.expectedVersions as MutableMap<DocumentId, DocumentVersion>)[secondDocument] =
        DocumentVersion(8)
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.edits.getValue(firstDocument) as MutableList<RangeReplacement>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.resourceOperations as MutableList<WorkspaceResourceOperation>).clear()
    }

    val (copiedVersions, copiedEdits, title, copiedResources, copiedAnnotations) = edit
    assertEquals(edit.expectedVersions, copiedVersions)
    assertEquals(edit.edits, copiedEdits)
    assertEquals("Rename", title)
    assertEquals(edit.resourceOperations, copiedResources)
    assertEquals(edit.annotationDescriptions, copiedAnnotations)
    assertEquals(edit, edit.copy())
    assertEquals(edit.hashCode(), edit.copy().hashCode())
  }

  @Test
  fun workspacePreviewAndApplyResultsCannotBeMutatedAfterPublication() {
    val documents = linkedSetOf(firstDocument)
    val resources = linkedSetOf("file:///created.kt")
    val warnings = mutableListOf("Review generated import")
    val preview = WorkspaceEditPreview("Rename", documents, resources, 2, warnings)

    documents.add(secondDocument)
    resources.clear()
    warnings.clear()

    assertEquals(setOf(firstDocument), preview.affectedDocuments)
    assertEquals(setOf("file:///created.kt"), preview.affectedResources)
    assertEquals(listOf("Review generated import"), preview.warnings)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.affectedDocuments as MutableSet<DocumentId>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.warnings as MutableList<String>).clear()
    }
    assertEquals(preview, preview.copy())

    val resultingVersions = linkedMapOf(firstDocument to DocumentVersion(4))
    val applied = WorkspaceEditApplyResult.Applied(resultingVersions)
    resultingVersions[secondDocument] = DocumentVersion(1)
    assertEquals(mapOf(firstDocument to DocumentVersion(4)), applied.resultingVersions)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (applied.resultingVersions as MutableMap<DocumentId, DocumentVersion>)[secondDocument] =
        DocumentVersion(5)
    }
    assertEquals(applied, applied.copy())

    val conflicts = linkedMapOf(
      firstDocument to (DocumentVersion(3) to DocumentVersion(4)),
    )
    val conflict = WorkspaceEditApplyResult.VersionConflict(conflicts)
    conflicts.clear()
    assertEquals(1, conflict.conflicts.size)
    assertEquals(conflict, conflict.copy())
  }

  @Test
  fun refactoringPreviewOwnsCollectionsAndValidatesConfidence() {
    val affected = linkedSetOf(firstDocument)
    val warnings = mutableListOf("Potentially changes public API")
    val edit = WorkspaceEdit(
      expectedVersions = mapOf(firstDocument to DocumentVersion(3)),
      edits = mapOf(firstDocument to listOf(RangeReplacement(range, "renamed"))),
      title = "Rename",
    )
    val preview = RefactoringPreview(
      title = "Rename symbol",
      affectedDocuments = affected,
      edit = edit,
      warnings = warnings,
      confidence = 0.85f,
    )

    affected.add(secondDocument)
    warnings.clear()

    assertEquals(setOf(firstDocument), preview.affectedDocuments)
    assertEquals(listOf("Potentially changes public API"), preview.warnings)
    assertEquals(preview, preview.copy())
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.affectedDocuments as MutableSet<DocumentId>).clear()
    }
    assertThrows(IllegalArgumentException::class.java) {
      preview.copy(confidence = 1.1f)
    }
  }
}
