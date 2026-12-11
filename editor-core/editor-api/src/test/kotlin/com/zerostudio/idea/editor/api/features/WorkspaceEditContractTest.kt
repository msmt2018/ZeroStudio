package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkspaceEditContractTest {
  private val document = DocumentId("file:///workspace/a.kt")
  private val range = TextRange(TextOffset(1), TextOffset(4))
  private val version = DocumentVersion(7)

  @Test
  fun workspaceEditDeepSnapshotsExpectedVersionsNestedEditsAndMetadata() {
    val versions = linkedMapOf(document to version)
    val replacements = mutableListOf(RangeReplacement(range, "new"))
    val editMap = linkedMapOf(document to replacements)
    val operations = mutableListOf<WorkspaceResourceOperation>(
      WorkspaceResourceOperation.CreateFile("file:///workspace/new.kt"),
    )
    val annotations = linkedMapOf("refactor" to "Rename symbol")
    val edit = WorkspaceEdit(versions, editMap, "Rename", operations, annotations)

    versions.clear()
    replacements.clear()
    editMap.clear()
    operations.clear()
    annotations.clear()

    assertEquals(mapOf(document to version), edit.expectedVersions)
    assertEquals(listOf(RangeReplacement(range, "new")), edit.edits[document])
    assertEquals(1, edit.resourceOperations.size)
    assertEquals(mapOf("refactor" to "Rename symbol"), edit.annotationDescriptions)

    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.expectedVersions as MutableMap<DocumentId, DocumentVersion>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.edits as MutableMap<DocumentId, List<RangeReplacement>>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.edits.getValue(document) as MutableList<RangeReplacement>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.resourceOperations as MutableList<WorkspaceResourceOperation>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (edit.annotationDescriptions as MutableMap<String, String>).clear()
    }

    assertEquals(edit, edit.copy())
    assertEquals(edit.hashCode(), edit.copy().hashCode())
    val (versionSnapshot, editSnapshot, title, operationSnapshot, annotationSnapshot) = edit
    assertEquals(edit.expectedVersions, versionSnapshot)
    assertEquals(edit.edits, editSnapshot)
    assertEquals("Rename", title)
    assertEquals(edit.resourceOperations, operationSnapshot)
    assertEquals(edit.annotationDescriptions, annotationSnapshot)
  }

  @Test
  fun workspacePreviewSnapshotsCollectionsAndValidatesCount() {
    val documents = linkedSetOf(document)
    val resources = linkedSetOf("file:///workspace/new.kt")
    val warnings = mutableListOf("Review generated import")
    val preview = WorkspaceEditPreview("Preview", documents, resources, 2, warnings)
    documents.clear()
    resources.clear()
    warnings.clear()

    assertEquals(setOf(document), preview.affectedDocuments)
    assertEquals(setOf("file:///workspace/new.kt"), preview.affectedResources)
    assertEquals(listOf("Review generated import"), preview.warnings)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.affectedDocuments as MutableSet<DocumentId>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.affectedResources as MutableSet<String>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.warnings as MutableList<String>).clear()
    }
    assertEquals(preview, preview.copy())
    assertEquals(preview.hashCode(), preview.copy().hashCode())
    val (_, documentSnapshot, resourceSnapshot, count, warningSnapshot) = preview
    assertEquals(preview.affectedDocuments, documentSnapshot)
    assertEquals(preview.affectedResources, resourceSnapshot)
    assertEquals(2, count)
    assertEquals(preview.warnings, warningSnapshot)

    assertThrows(IllegalArgumentException::class.java) {
      WorkspaceEditPreview("Preview", emptySet(), emptySet(), -1)
    }
  }

  @Test
  fun applyResultsSnapshotMapsAndPreserveValueSemantics() {
    val resulting = linkedMapOf(document to DocumentVersion(8))
    val applied = WorkspaceEditApplyResult.Applied(resulting)
    resulting.clear()
    assertEquals(mapOf(document to DocumentVersion(8)), applied.resultingVersions)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (applied.resultingVersions as MutableMap<DocumentId, DocumentVersion>).clear()
    }
    assertEquals(applied, applied.copy())
    assertEquals(applied.hashCode(), applied.copy().hashCode())
    val (appliedVersions) = applied
    assertEquals(applied.resultingVersions, appliedVersions)

    val conflicts = linkedMapOf(document to (DocumentVersion(7) to DocumentVersion(6)))
    val conflict = WorkspaceEditApplyResult.VersionConflict(conflicts)
    conflicts.clear()
    assertEquals(1, conflict.conflicts.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (conflict.conflicts as MutableMap<DocumentId, Pair<DocumentVersion, DocumentVersion>>).clear()
    }
    assertEquals(conflict, conflict.copy())
    assertEquals(conflict.hashCode(), conflict.copy().hashCode())
    val (conflictSnapshot) = conflict
    assertEquals(conflict.conflicts, conflictSnapshot)
  }

  @Test
  fun refactoringPreviewSnapshotsAffectedDocumentsAndWarningsAndValidatesConfidence() {
    val versions = mapOf(document to version)
    val replacements = mapOf(document to listOf(RangeReplacement(range, "symbol")))
    val workspaceEdit = WorkspaceEdit(versions, replacements, "Rename")
    val affected = linkedSetOf(document)
    val warnings = mutableListOf("May update references")
    val preview = RefactoringPreview("Rename", affected, workspaceEdit, warnings, 0.85f)
    affected.clear()
    warnings.clear()

    assertEquals(setOf(document), preview.affectedDocuments)
    assertEquals(listOf("May update references"), preview.warnings)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.affectedDocuments as MutableSet<DocumentId>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (preview.warnings as MutableList<String>).clear()
    }
    assertEquals(preview, preview.copy())
    assertEquals(preview.hashCode(), preview.copy().hashCode())
    val (_, affectedSnapshot, nestedEdit, warningSnapshot, confidence) = preview
    assertEquals(preview.affectedDocuments, affectedSnapshot)
    assertEquals(workspaceEdit, nestedEdit)
    assertEquals(preview.warnings, warningSnapshot)
    assertEquals(0.85f, confidence!!, 0f)

    assertThrows(IllegalArgumentException::class.java) {
      RefactoringPreview("Rename", setOf(document), workspaceEdit, confidence = Float.NaN)
    }
  }

  @Test
  fun workspaceEditRejectsMissingVersionAndInvalidResourceOperation() {
    assertThrows(IllegalArgumentException::class.java) {
      WorkspaceEdit(emptyMap(), mapOf(document to listOf(RangeReplacement(range, "x"))), "Edit")
    }
    assertThrows(IllegalArgumentException::class.java) {
      WorkspaceEdit(
        emptyMap(),
        emptyMap(),
        "Edit",
        listOf(WorkspaceResourceOperation.RenameFile("same", "same")),
      )
    }
  }
}
