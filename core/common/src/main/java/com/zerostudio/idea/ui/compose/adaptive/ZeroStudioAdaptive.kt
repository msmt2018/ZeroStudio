package com.zerostudio.idea.ui.compose.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material 3 window breakpoints used consistently by ZeroStudio screens. */
@Immutable
enum class ZeroStudioWindowClass { Compact, Medium, Expanded }

@Immutable
data class ZeroStudioWindowInfo(
    val widthClass: ZeroStudioWindowClass,
    val width: Dp,
    val isLargeScreen: Boolean,
    val isTwoPane: Boolean,
)

@Composable
fun ZeroStudioAdaptiveLayout(
    modifier: Modifier = Modifier,
    compact: @Composable () -> Unit,
    medium: @Composable (ZeroStudioWindowInfo) -> Unit = { compact() },
    expanded: @Composable (ZeroStudioWindowInfo) -> Unit = { medium(it) },
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthClass = when {
            maxWidth < 600.dp -> ZeroStudioWindowClass.Compact
            maxWidth < 840.dp -> ZeroStudioWindowClass.Medium
            else -> ZeroStudioWindowClass.Expanded
        }
        val info = ZeroStudioWindowInfo(
            widthClass = widthClass,
            width = maxWidth,
            isLargeScreen = widthClass != ZeroStudioWindowClass.Compact,
            isTwoPane = widthClass == ZeroStudioWindowClass.Expanded,
        )
        when (widthClass) {
            ZeroStudioWindowClass.Compact -> compact()
            ZeroStudioWindowClass.Medium -> medium(info)
            ZeroStudioWindowClass.Expanded -> expanded(info)
        }
    }
}

@Composable
fun ZeroStudioCenteredContent(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 720.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
        Box(Modifier.fillMaxWidth().widthIn(max = maxWidth)) { content() }
    }
}

@Composable
fun ZeroStudioTwoPane(
    modifier: Modifier = Modifier,
    listPane: @Composable () -> Unit,
    detailPane: @Composable () -> Unit,
    listWeight: Float = 0.38f,
) {
    Row(modifier = modifier.fillMaxSize()) {
        Box(Modifier.weight(listWeight).fillMaxSize()) { listPane() }
        Box(Modifier.weight(1f - listWeight).fillMaxSize()) { detailPane() }
    }
}
