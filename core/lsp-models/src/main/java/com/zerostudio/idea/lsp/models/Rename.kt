package com.zerostudio.idea.lsp.models

import com.zerostudio.idea.lsp.CancellableRequestParams
import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import com.zerostudio.idea.progress.ICancelChecker
import java.nio.file.Path

data class RenameParams(
    var file: Path,
    var position: Position,
    var newName: String,
    override val cancelChecker: ICancelChecker,
) : CancellableRequestParams

data class PrepareRenameResult(
    var range: Range,
    var placeholder: String,
    var isSupported: Boolean = true,
)

data class WorkspaceEdit(
    var documentChanges: List<DocumentChange> = emptyList(),
)
