package com.zerostudio.idea.terminal.ui.screens.terminal

import android.content.res.Configuration
import android.content.res.Resources
import android.media.MediaPlayer
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.blankj.utilcode.util.ClipboardUtils
import com.zerostudio.idea.terminal.crashhandler.CrashHandler
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.libcommons.createFileIfNot
import com.zerostudio.idea.terminal.libcommons.dpToPx
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.ui.activities.terminal.MainActivity
import com.zerostudio.idea.terminal.ui.screens.settings.CloseLastSessionBehavior
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.SpecialButton
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysView
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class TerminalBackEnd(val terminal: TerminalView,val activity: MainActivity) : TerminalViewClient, TerminalSessionClient {
    override fun onTextChanged(changedSession: TerminalSession) {
        if (terminal.currentSession == changedSession) {
            terminal.onScreenUpdated()
        }
    }
    
    override fun onTitleChanged(changedSession: TerminalSession) {
        val title = changedSession.title ?: return
        val service = activity.sessionBinder?.getService() ?: return
        val sessionId = activity.sessionBinder?.getSessionId(changedSession) ?: return
        service.updateTerminalTitle(sessionId, title)
    }
    
    override fun onSessionFinished(finishedSession: TerminalSession) {
        CrashHandler.event("TerminalSession.finished exitStatus=${finishedSession.exitStatus}")
        activity.sessionBinder?.getService()?.stopAudioWhenUnused()
    }
    
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        ClipboardUtils.copyText("Terminal", text)
    }
    
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clip = ClipboardUtils.getText().toString()
        if (clip.trim { it <= ' ' }.isNotEmpty() && terminal.mEmulator != null) {
            terminal.mEmulator.paste(clip)
        }
    }

    override fun setTerminalShellPid(
        session: TerminalSession,
        pid: Int
    ) {}


    override fun onBell(session: TerminalSession) {
        if (Settings.bell){
            activity.lifecycleScope.launch{
                val bellFile = activity.cacheDir.child("bell.oga")
                if (bellFile.exists().not()){
                    bellFile.createNewFile()
                    withContext(Dispatchers.IO){
                        activity.assets.open("bell.oga").use { assetIS ->
                            FileOutputStream(bellFile).use { bellFileOutS ->
                                assetIS.copyTo(bellFileOutS)
                            }
                        }
                    }

                }

                val mediaPlayer = MediaPlayer()
                mediaPlayer.setOnCompletionListener{
                    it?.release()
                }
                mediaPlayer.setDataSource(bellFile.absolutePath)
                mediaPlayer.prepare()
                mediaPlayer.start()
            }
        }
    }
    
    override fun onColorsChanged(session: TerminalSession) {}
    
    override fun onTerminalCursorStateChange(state: Boolean) {}
    
    override fun getTerminalCursorStyle(): Int {
        return TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
    }
    
    override fun logError(tag: String?, message: String?) {
        Log.e(tag.toString(), message.toString())
    }
    
    override fun logWarn(tag: String?, message: String?) {
        Log.w(tag.toString(), message.toString())
    }
    
    override fun logInfo(tag: String?, message: String?) {
        Log.i(tag.toString(), message.toString())
    }
    
    override fun logDebug(tag: String?, message: String?) {
        Log.d(tag.toString(), message.toString())
    }
    
    override fun logVerbose(tag: String?, message: String?) {
        Log.v(tag.toString(), message.toString())
    }
    
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
        Log.e(tag.toString(), message.toString())
        e?.printStackTrace()
    }
    
    override fun logStackTrace(tag: String?, e: Exception?) {
        e?.printStackTrace()
    }

    override fun onScale(scale: Float): Float {
        val fontScale = scale.coerceIn(11f, 45f)
        terminal.setTextSize(fontScale.toInt())
        return fontScale
    }

    val isHardwareKeyboardConnected: Boolean
        get() {
            val config = Resources.getSystem().configuration
            return config.keyboard != Configuration.KEYBOARD_NOKEYS
        }


    override fun onSingleTapUp(e: MotionEvent) {
        if (!(isHardwareKeyboardConnected && Settings.hide_soft_keyboard_if_hwd)){
            showSoftInput()
        }
    }
    
    override fun shouldBackButtonBeMappedToEscape(): Boolean {
        return false
    }
    
    override fun shouldEnforceCharBasedInput(): Boolean {
        return Settings.input_mode != 1 // TYPE_NULL mode uses TYPE_NULL inputType
    }

    override fun shouldUseCtrlSpaceWorkaround(): Boolean {
        return true
    }
    
    override fun isTerminalViewSelected(): Boolean {
        return true
    }
    
    override fun copyModeChanged(copyMode: Boolean) {}
    
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (KeyShortcutHandler.handle(keyCode, e, activity)) {
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning) {
            val service = activity.sessionBinder!!.getService()
            val currentId = service.currentSession.value.first
            val sessionKeys = service.sessionOrder.toList()
            
            if (sessionKeys.size <= 1) {
                // Last session
                if (Settings.close_last_session_behavior == CloseLastSessionBehavior.NEW_SESSION) {
                    // Create new session BEFORE terminating old one to prevent service stopSelf()
                    val newSessionId = generateUniqueSessionId(service.sessionOrder.toList())
                    terminalView.get()?.let {
                        val client = TerminalBackEnd(it, activity)
                        activity.sessionBinder!!.createSession(newSessionId, client, activity, workingMode = Settings.working_Mode)
                    }
                    changeSession(activity, newSessionId)
                    // Now safe to terminate the old session
                    activity.sessionBinder?.terminateSession(currentId)
                } else {
                    // Exit app - terminate then finish
                    activity.sessionBinder?.terminateSession(currentId)
                    if (service.sessionOrder.isEmpty()) {
                        activity.finish()
                    }
                }
            } else {
                // Not last session - switch to next and terminate current
                changeSession(activity, service.sessionOrder.first { it != currentId })
                activity.sessionBinder?.terminateSession(currentId)
            }
            return true
        }
        return false
    }
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean {
        return false
    }
    
    override fun onLongPress(event: MotionEvent): Boolean {
        return false
    }
    
    // keys
    override fun readControlKey(): Boolean {
        val state = virtualKeysView.get()?.readSpecialButton(
            SpecialButton.CTRL, true)
        return state != null && state
    }
    
    override fun readAltKey(): Boolean {
       val state = virtualKeysView.get()?.readSpecialButton(
           SpecialButton.ALT, true)
        return state != null && state
    }
    
    override fun readShiftKey(): Boolean {
        val state = virtualKeysView.get()?.readSpecialButton(
            SpecialButton.SHIFT, true)
        return state != null && state
    }
    
    override fun readFnKey(): Boolean {
        val state = virtualKeysView.get()?.readSpecialButton(
            SpecialButton.FN, true)
        return state != null && state
    }
    
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
        return false
    }
    
    override fun onEmulatorSet() {
        setTerminalCursorBlinkingState(true)
    }
    
    private fun setTerminalCursorBlinkingState(start: Boolean) {
        if (terminal.mEmulator != null) {
            terminal.setTerminalCursorBlinkerState(start, true)
        }
    }
    
    private fun showSoftInput() {
        terminal.requestFocus()
        WindowInsetsControllerCompat(activity.window, terminal).show(WindowInsetsCompat.Type.ime())
    }

    private fun generateUniqueSessionId(existingIds: List<String>): String {
        var index = 1
        var newId: String
        do {
            newId = "main$index"
            index++
        } while (newId in existingIds)
        return newId
    }
}
