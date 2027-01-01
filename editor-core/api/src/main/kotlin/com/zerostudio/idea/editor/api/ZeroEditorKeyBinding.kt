package com.zerostudio.idea.editor.api

import android.view.KeyEvent

/**
 * An editor-local physical key chord.
 *
 * This value object does not intercept Android key events. The IDE host decides when to offer an
 * event to [ZeroEditorCommandRegistry.dispatchKey], allowing Sora's own key handler to retain
 * ownership of native editing shortcuts.
 */
data class ZeroEditorKeyBinding(
    val keyCode: Int,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val meta: Boolean = false,
) {

    init {
        require(keyCode > KeyEvent.KEYCODE_UNKNOWN) { "keyCode must identify a real key" }
    }

    fun matches(keyCode: Int, metaState: Int): Boolean {
        if (this.keyCode != keyCode) return false

        val actualCtrl = metaState and KeyEvent.META_CTRL_ON != 0
        val actualShift = metaState and KeyEvent.META_SHIFT_ON != 0
        val actualAlt = metaState and KeyEvent.META_ALT_ON != 0
        val actualMeta = metaState and KeyEvent.META_META_ON != 0

        return ctrl == actualCtrl &&
            shift == actualShift &&
            alt == actualAlt &&
            meta == actualMeta
    }

    fun matches(event: KeyEvent): Boolean = matches(event.keyCode, event.metaState)

    companion object {
        fun from(event: KeyEvent): ZeroEditorKeyBinding = ZeroEditorKeyBinding(
            keyCode = event.keyCode,
            ctrl = event.isCtrlPressed,
            shift = event.isShiftPressed,
            alt = event.isAltPressed,
            meta = event.isMetaPressed,
        )
    }
}
