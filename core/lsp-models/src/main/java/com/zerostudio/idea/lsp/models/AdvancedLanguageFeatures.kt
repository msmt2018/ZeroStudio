package com.zerostudio.idea.lsp.models

import com.zerostudio.idea.lsp.CancellableRequestParams
import com.zerostudio.idea.models.Location
import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import com.zerostudio.idea.progress.ICancelChecker
import java.nio.file.Path

data class InlayHint(
    var position: Position,
    var label: String,
    var kind: InlayHintKind = InlayHintKind.Type,
)

enum class InlayHintKind {
  Type,
  Parameter,
}

data class DocumentLink(
    var range: Range,
    var target: String? = null,
    var tooltip: String? = null,
)

data class CodeLens(
    var range: Range,
    var command: Command? = null,
    var data: Any? = null,
)

data class CallHierarchyItem(
    var name: String,
    var kind: SymbolKind,
    var location: Location,
)

data class TypeHierarchyItem(
    var name: String,
    var kind: SymbolKind,
    var location: Location,
)

data class InlayHintParams(
    var file: Path,
    var range: Range,
    override val cancelChecker: ICancelChecker,
) : CancellableRequestParams
