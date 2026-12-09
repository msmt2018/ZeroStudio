package com.zerostudio.idea.git.compose

import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.runtime.Composable
import com.zerostudio.idea.git.style.MyStyleKt

@Composable
fun ListItemToggleButton(
    checked: Boolean,
    onCheckedChange:(Boolean)->Unit,
    content:@Composable ()->Unit,
) {
    FilledTonalIconToggleButton(
        shape = MyStyleKt.ToggleButton.defaultShape(),
        colors = MyStyleKt.ToggleButton.defaultColors(),
        checked = checked,
        onCheckedChange = onCheckedChange,
    ) {
        content()
    }
}

