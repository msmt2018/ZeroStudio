package com.zerostudio.idea.terminal.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.terminal.TerminalEmulator
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import com.zerostudio.idea.terminal.view.TerminalView
import com.zerostudio.idea.terminal.view.TerminalViewClient
import com.zerostudio.idea.terminal.ui.theme.colorscheme.ColorSchemeManager

/**
 * Terminal client shared by embedded terminal surfaces.
 * Output, clipboard operations and keyboard input use the real TerminalSession.
 */
class EmbeddedTerminalClient(
    context: Context,
    private val onSessionFinished: (Int) -> Unit = {},
) : TerminalSessionClient, TerminalViewClient {
    private val appContext = context.applicationContext

    @Volatile
    var terminalView: TerminalView? = null
        private set

    override fun onTextChanged(changedSession: TerminalSession) {
        terminalView?.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession) = Unit

    override fun onSessionFinished(finishedSession: TerminalSession) {
        terminalView?.onScreenUpdated()
        onSessionFinished(finishedSession.exitStatus)
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val target = session ?: return
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        val text = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(appContext)
            ?.toString()
            ?: return
        val bytes = text.toByteArray(Charsets.UTF_8)
        target.write(bytes, 0, bytes.size)
    }

    override fun onBell(session: TerminalSession) = Unit

    override fun onColorsChanged(session: TerminalSession) {
        terminalView?.invalidate()
    }

    override fun onTerminalCursorStateChange(state: Boolean) {
        terminalView?.invalidate()
    }

    override fun setTerminalShellPid(session: TerminalSession, pid: Int) = Unit

    override fun getTerminalCursorStyle(): Int =
        TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }

    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        Log.e(tag, message, e)
    }

    override fun logStackTrace(tag: String, e: Exception) {
        Log.e(tag, "Terminal session error", e)
    }

    override fun onScale(scale: Float): Float = scale.coerceIn(0.8f, 1.25f)

    override fun onSingleTapUp(e: MotionEvent) {
        val view = terminalView ?: return
        val inputManager =
            appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                ?: return
        view.post {
            view.requestFocus()
            inputManager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false
    override fun readControlKey(): Boolean = false
    override fun readAltKey(): Boolean = false
    override fun readShiftKey(): Boolean = false
    override fun readFnKey(): Boolean = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false
    override fun onEmulatorSet() = Unit

    fun attach(view: TerminalView, session: TerminalSession) {
        terminalView = view
        view.setTerminalViewClient(this)
        if (view.currentSession !== session) {
            view.attachSession(session)
        }
        view.onScreenUpdated()
    }

    fun detach(view: TerminalView) {
        if (terminalView === view) {
            terminalView = null
        }
    }
}

/** Compose host for a real terminal:app TerminalSession. */
@Composable
fun EmbeddedTerminalView(
    session: TerminalSession,
    client: EmbeddedTerminalClient,
    modifier: Modifier = Modifier,
) {
    val textSizePx = with(LocalDensity.current) { 12.sp.roundToPx() }
    val appDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    SideEffect {
        ColorSchemeManager.applyOnboardingPreviewScheme()
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            TerminalView(viewContext, null).apply {
                setTextSize(textSizePx)
                isFocusable = true
                isFocusableInTouchMode = true
                ColorSchemeManager.applyOnboardingPreviewScheme()
                setBackgroundColor(ColorSchemeManager.currentScheme.value.background)
                client.attach(this, session)
                mEmulator?.mColors?.reset()
                onScreenUpdated()
            }
        },
        update = { view ->
            ColorSchemeManager.applyOnboardingPreviewScheme()
            view.setBackgroundColor(ColorSchemeManager.currentScheme.value.background)
            client.attach(view, session)
            view.mEmulator?.mColors?.reset()
            view.onScreenUpdated()
        },
    )

    DisposableEffect(client, appDarkTheme) {
        onDispose {
            client.terminalView?.let(client::detach)
            ColorSchemeManager.syncDefaultSchemeWithAppTheme(appDarkTheme)
            ColorSchemeManager.applyCurrentSchemeToTerminal()
        }
    }
}
