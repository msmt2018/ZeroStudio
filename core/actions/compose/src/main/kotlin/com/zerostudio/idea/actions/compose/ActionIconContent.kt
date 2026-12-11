package com.zerostudio.idea.actions.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.core.model.ActionIcon

/**
 * Resolves a Core icon descriptor into host-owned Compose content.
 *
 * Resource lookup, vector loading and extension icon resolution remain outside Core. Implementors
 * must be deterministic for a descriptor and must not retain a composition or host lifecycle.
 */
fun interface ActionIconContent {
    @Composable
    fun Content(
        icon: ActionIcon,
        modifier: Modifier,
        contentDescription: String?,
    )
}
