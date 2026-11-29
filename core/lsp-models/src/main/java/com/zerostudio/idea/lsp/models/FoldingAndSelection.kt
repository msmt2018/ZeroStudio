package com.zerostudio.idea.lsp.models

import com.zerostudio.idea.lsp.CancellableRequestParams
import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import com.zerostudio.idea.progress.ICancelChecker
import java.nio.file.Path

data class FoldingRange(
    var startLine: Int,
    var startCharacter: Int = 0,
    var endLine: Int,
    var endCharacter: Int = 0,
    var kind: FoldingRangeKind = FoldingRangeKind.Region,
)

enum class FoldingRangeKind {
  Comment,
  Imports,
  Region,
}

data class SelectionRange(
    var range: Range,
    var parent: SelectionRange? = null,
)

data class SelectionRangesParams(
    var file: Path,
    var positions: List<Position>,
    override val cancelChecker: ICancelChecker,
) : CancellableRequestParams
