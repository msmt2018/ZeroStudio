package com.zerostudio.idea.terminal.emulator.adapter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.util.Log
import com.zerostudio.idea.terminal.terminal.TerminalEmulator
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import com.zerostudio.idea.terminal.view.TerminalView
import com.zerostudio.idea.terminal.view.TerminalViewClient
import java.io.Closeable

class RuntimeTerminalViewClient(
    private val context: Context,
    private val onExit: (Int) -> Unit = {},
) : TerminalSessionClient, TerminalViewClient, Closeable {
    @Volatile private var terminalView: TerminalView? = null
    @Volatile private var closed = false
    @Volatile var controlPressed: Boolean = false
    @Volatile var altPressed: Boolean = false
    @Volatile var shiftPressed: Boolean = false

    fun attach(view: TerminalView, session: TerminalSession) {
        terminalView = view
        view.setTerminalViewClient(this)
        if (view.currentSession !== session) view.attachSession(session)
        view.onScreenUpdated()
    }

    fun detach(view: TerminalView) {
        if (terminalView === view) terminalView = null
    }

    fun detachFromCurrentView() {
        terminalView = null
    }

    override fun onTextChanged(changedSession: TerminalSession) {
        terminalView?.post { terminalView?.onScreenUpdated() }
    }
    override fun onTitleChanged(changedSession: TerminalSession) = Unit
    override fun onSessionFinished(finishedSession: TerminalSession) {
        terminalView?.post { terminalView?.onScreenUpdated() }
        if (!closed) onExit(finishedSession.exitStatus)
    }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val target = session ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(context)?.toString() ?: return
        val bytes = text.toByteArray(Charsets.UTF_8)
        target.write(bytes, 0, bytes.size)
    }
    override fun onBell(session: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) { terminalView?.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) { terminalView?.invalidate() }
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) = Unit
    override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

    override fun onScale(scale: Float): Float = scale.coerceIn(0.75f, 1.5f)
    override fun onSingleTapUp(e: MotionEvent) {
        val view = terminalView ?: return
        view.requestFocus()
        val input = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        input.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = terminalView?.hasFocus() == true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false
    override fun readControlKey(): Boolean = controlPressed
    override fun readAltKey(): Boolean = altPressed
    override fun readShiftKey(): Boolean = shiftPressed
    override fun readFnKey(): Boolean = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false
    override fun onEmulatorSet() = Unit

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "Terminal UI session error", e) }

    override fun close() {
        closed = true
        controlPressed = false
        altPressed = false
        shiftPressed = false
        terminalView = null
    }
}
