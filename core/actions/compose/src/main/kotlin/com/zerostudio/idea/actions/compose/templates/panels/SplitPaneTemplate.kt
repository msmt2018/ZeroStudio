package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionSplitOrientation
import com.zerostudio.idea.actions.compose.components.ActionSplitPane

@Composable
fun SplitPaneTemplate(
    ratio: Float, onRatioChange: (Float) -> Unit, modifier: Modifier = Modifier,
    orientation: ActionSplitOrientation = ActionSplitOrientation.HORIZONTAL,
    minimumPaneFraction: Float = 0.15f, dividerThickness: Dp = 8.dp,
    first: @Composable () -> Unit, second: @Composable () -> Unit,
) = ActionSplitPane(first, second, ratio, onRatioChange, modifier, orientation, minimumPaneFraction, dividerThickness)
