package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class ActionSplitOrientation { HORIZONTAL, VERTICAL }

/** Two-pane layout with a host-controlled, accessible and draggable divider ratio. */
@Composable
fun ActionSplitPane(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    ratio: Float,
    onRatioChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    orientation: ActionSplitOrientation = ActionSplitOrientation.HORIZONTAL,
    minimumPaneFraction: Float = 0.15f,
    dividerThickness: Dp = 8.dp,
) {
    require(ratio.isFinite() && ratio in 0f..1f) { "Split ratio must be finite and between 0 and 1" }
    require(minimumPaneFraction.isFinite() && minimumPaneFraction in 0f..0.5f)
    require(ratio in minimumPaneFraction..(1f - minimumPaneFraction)) {
        "Split ratio must respect minimumPaneFraction"
    }
    require(dividerThickness > 0.dp)

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val axisSize = if (orientation == ActionSplitOrientation.HORIZONTAL) containerSize.width else containerSize.height
    val dragState = rememberDraggableState { delta ->
        if (axisSize > 0) onRatioChange(
            (ratio + delta / axisSize.toFloat()).coerceIn(minimumPaneFraction, 1f - minimumPaneFraction),
        )
    }
    val dividerModifier = Modifier
        .then(
            if (orientation == ActionSplitOrientation.HORIZONTAL) {
                Modifier.width(dividerThickness).fillMaxHeight()
            } else Modifier.height(dividerThickness).fillMaxWidth(),
        )
        .background(MaterialTheme.colorScheme.outlineVariant)
        .draggable(
            state = dragState,
            orientation = if (orientation == ActionSplitOrientation.HORIZONTAL) Orientation.Horizontal else Orientation.Vertical,
        )
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(
                ratio, minimumPaneFraction..(1f - minimumPaneFraction),
            )
            stateDescription = "First pane " + (ratio * 100f).roundToInt() + " percent"
        }

    if (orientation == ActionSplitOrientation.HORIZONTAL) {
        Row(modifier.onSizeChanged { containerSize = it }) {
            Box(Modifier.weight(ratio).fillMaxHeight()) { first() }
            Box(dividerModifier)
            Box(Modifier.weight(1f - ratio).fillMaxHeight()) { second() }
        }
    } else {
        Column(modifier.onSizeChanged { containerSize = it }) {
            Box(Modifier.weight(ratio).fillMaxWidth()) { first() }
            Box(dividerModifier)
            Box(Modifier.weight(1f - ratio).fillMaxWidth()) { second() }
        }
    }
}
