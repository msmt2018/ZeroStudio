package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.eclipse.lsp4j.TextEdit as LspTextEdit

/** Converts official LSP4J TextEdit values into a version-checked editor transaction. */
object LspTextEditMapper {
  suspend fun toTransaction(
    edits: List<LspTextEdit>,
    snapshot: DocumentSnapshot,
    expectedVersion: DocumentVersion = snapshot.version,
    label: String = "LSP workspace edit",
    origin: EditOrigin = EditOrigin.CODE_ACTION,
    positionEncoding: org.eclipse.lsp4j.PositionEncodingKind = org.eclipse.lsp4j.PositionEncodingKind.UTF16,
  ): EditTransaction {
    require(expectedVersion == snapshot.version) {
      "LSP edit was produced for a stale document snapshot"
    }

    val mapper = LspPositionMapper(snapshot, positionEncoding)
    val converted = edits.map { edit ->
      TextEdit(
        range = mapper.toEditorRange(edit.range),
        replacement = edit.newText ?: "",
      )
    }.sortedBy { it.range.start.byteOffset }

    return EditTransaction(
      expectedVersion = expectedVersion,
      edits = converted,
      label = label,
      origin = origin,
    )
  }
}
