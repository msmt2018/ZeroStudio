package com.zerostudio.idea.editor.api

import android.view.MotionEvent

/**
 * Observation-only bridge for Host-owned pointer gesture recognition.
 *
 * Sora processes each event before this listener is invoked. The MotionEvent is borrowed and must
 * not be retained after the callback returns; call MotionEvent.obtain(event) when a copy is needed.
 * Implementations must not consume or recycle the supplied event.
 */
fun interface ZeroEditorPointerInputListener {
    fun onPointerEvent(editor: ZeroEditor, event: MotionEvent)
}
