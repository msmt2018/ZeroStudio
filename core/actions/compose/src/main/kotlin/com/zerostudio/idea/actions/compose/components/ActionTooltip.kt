package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Material 3 tooltip boundary for Action controls.
 *
 * The tooltip is descriptive only: the wrapped control retains its own click, focus and
 * accessibility semantics. Callers may hoist [state] when tooltip visibility must be coordinated
 * with keyboard navigation or another host surface; the default state is composition-scoped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionTooltip(
    text: String,
    modifier: Modifier = Modifier,
    state: TooltipState? = null,
    content: @Composable () -> Unit,
) {
    require(text.isNotBlank()) { "Action tooltip text cannot be blank" }
    val resolvedState = state ?: rememberTooltipState()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(text = text)
            }
        },
        state = resolvedState,
        modifier = modifier,
        enableUserInput = true,
        focusable = true,
        content = content,
    )
}
