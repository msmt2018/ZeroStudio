package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
    dividerThickness: Dp = 1.dp,
    dividerContentDescription: String = "Pane divider",
    dividerStateDescription: (Float) -> String = {
        "First pane " + (it * 100f).roundToInt() + " percent"
    },
    keyboardStep: Float = 0.05f,
) {
    require(ratio.isFinite() && ratio in 0f..1f) { "Split ratio must be finite and between 0 and 1" }
    require(minimumPaneFraction.isFinite() && minimumPaneFraction in 0f..0.5f)
    require(ratio in minimumPaneFraction..(1f - minimumPaneFraction)) {
        "Split ratio must respect minimumPaneFraction"
    }
    require(dividerThickness > 0.dp)
    require(dividerContentDescription.isNotBlank())
    require(keyboardStep.isFinite() && keyboardStep > 0f && keyboardStep <= 1f)

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val axisSize = if (orientation == ActionSplitOrientation.HORIZONTAL) containerSize.width else containerSize.height
    val currentRatio by rememberUpdatedState(ratio)
    val currentAxisSize by rememberUpdatedState(axisSize)
    val currentMinimumPaneFraction by rememberUpdatedState(minimumPaneFraction)
    val currentOnRatioChange by rememberUpdatedState(onRatioChange)
    // Keep pointer deltas cumulative between host recompositions; the host remains the only
    // published ratio owner, while this transient accumulator exists only for the active gesture.
    val dragStartRatio = remember { floatArrayOf(ratio) }
    val accumulatedDragPixels = remember { floatArrayOf(0f) }
    val dragState = rememberDraggableState { delta ->
        val size = currentAxisSize
        if (size > 0) {
            accumulatedDragPixels[0] += delta
            currentOnRatioChange(
                (dragStartRatio[0] + accumulatedDragPixels[0] / size.toFloat())
                    .coerceIn(currentMinimumPaneFraction, 1f - currentMinimumPaneFraction),
            )
        }
    }
    val layoutDirection = LocalLayoutDirection.current
    val dividerModifier = Modifier
        .then(
            if (orientation == ActionSplitOrientation.HORIZONTAL) {
                Modifier.width(48.dp).fillMaxHeight()
            } else Modifier.height(48.dp).fillMaxWidth(),
        )
        .draggable(
            state = dragState,
            orientation = if (orientation == ActionSplitOrientation.HORIZONTAL) Orientation.Horizontal else Orientation.Vertical,
            onDragStarted = {
                dragStartRatio[0] = currentRatio
                accumulatedDragPixels[0] = 0f
            },
        )
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else {
                val direction = when (event.key) {
                    Key.DirectionLeft -> if (
                        orientation == ActionSplitOrientation.HORIZONTAL &&
                        layoutDirection == LayoutDirection.Ltr
                    ) -1f else if (
                        orientation == ActionSplitOrientation.HORIZONTAL &&
                        layoutDirection == LayoutDirection.Rtl
                    ) 1f else null
                    Key.DirectionRight -> if (
                        orientation == ActionSplitOrientation.HORIZONTAL &&
                        layoutDirection == LayoutDirection.Ltr
                    ) 1f else if (
                        orientation == ActionSplitOrientation.HORIZONTAL &&
                        layoutDirection == LayoutDirection.Rtl
                    ) -1f else null
                    Key.DirectionUp -> if (orientation == ActionSplitOrientation.VERTICAL) -1f else null
                    Key.DirectionDown -> if (orientation == ActionSplitOrientation.VERTICAL) 1f else null
                    else -> null
                }
                if (direction == null) {
                    false
                } else {
                    currentOnRatioChange(
                        (currentRatio + direction * keyboardStep)
                            .coerceIn(currentMinimumPaneFraction, 1f - currentMinimumPaneFraction),
                    )
                    true
                }
            }
        }
        .focusable()
        .semantics {
            role = Role.Slider
            contentDescription = dividerContentDescription
            progressBarRangeInfo = ProgressBarRangeInfo(
                ratio, minimumPaneFraction..(1f - minimumPaneFraction),
            )
            stateDescription = dividerStateDescription(ratio)
            setProgress { requested ->
                if (!requested.isFinite()) {
                    false
                } else {
                    currentOnRatioChange(
                        requested.coerceIn(currentMinimumPaneFraction, 1f - currentMinimumPaneFraction),
                    )
                    true
                }
            }
        }

    if (orientation == ActionSplitOrientation.HORIZONTAL) {
        Row(modifier.onSizeChanged { containerSize = it }) {
            Box(Modifier.weight(ratio).fillMaxHeight()) { first() }
            Box(dividerModifier) {
                Box(
                    Modifier.align(Alignment.Center)
                        .width(dividerThickness)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            Box(Modifier.weight(1f - ratio).fillMaxHeight()) { second() }
        }
    } else {
        Column(modifier.onSizeChanged { containerSize = it }) {
            Box(Modifier.weight(ratio).fillMaxWidth()) { first() }
            Box(dividerModifier) {
                Box(
                    Modifier.align(Alignment.Center)
                        .height(dividerThickness)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            Box(Modifier.weight(1f - ratio).fillMaxWidth()) { second() }
        }
    }
}
