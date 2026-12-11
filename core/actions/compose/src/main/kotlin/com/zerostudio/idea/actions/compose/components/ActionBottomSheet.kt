package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Material3 modal sheet container. The host may hoist SheetState to coordinate presentation with
 * navigation and saved UI state; when omitted, the component owns a composition-scoped state only.
 * Action tasks remain owned by ActionTaskOwner, never by the sheet's composition.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState? = null,
    skipPartiallyExpanded: Boolean = false,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val resolvedSheetState = sheetState
        ?: rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = resolvedSheetState,
        dragHandle = dragHandle,
        content = content,
    )
}
