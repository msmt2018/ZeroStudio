package com.zerostudio.idea.editor.api

import android.graphics.drawable.Drawable
import android.widget.ImageButton
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * A product-level action exposed by [ZeroEditor]'s selection toolbar.
 *
 * The action is evaluated when the toolbar is shown, not on every editor frame.
 */
class ZeroEditorTextActionItem(
    val title: String,
    val icon: Drawable,
    val shouldShow: (CodeEditor) -> Boolean = { true },
    val onClick: (CodeEditor) -> Unit,
) {
    internal var actionButton: ImageButton? = null
}
