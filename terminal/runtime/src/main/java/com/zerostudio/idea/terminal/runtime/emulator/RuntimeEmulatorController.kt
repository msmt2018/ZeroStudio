package com.zerostudio.idea.terminal.runtime.emulator

import android.view.KeyEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.input.RuntimeShortcutCommand
import com.zerostudio.idea.terminal.runtime.input.RuntimeShortcutManager
import com.zerostudio.idea.terminal.runtime.input.RuntimeVirtualKeyEngine
import com.zerostudio.idea.terminal.runtime.input.VirtualKeySpec
import com.zerostudio.idea.terminal.runtime.input.VirtualModifier
import com.zerostudio.idea.terminal.runtime.settings.RuntimeTerminalSettingsStore
import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Minimal rendering target implemented by :terminal:view's TerminalView wrapper,
 * an embedded popup mini-PTY, or a headless transcript recorder.
 */
interface TerminalSurfaceSink {
    fun onOutputBytes(bytes: ByteArray)
    fun onOutputGap(firstAvailableSequence: Long)
    fun onSessionExited(exitCode: Int)
    fun onTitleChanged(title: String) = Unit
    fun onShortcutTriggered(command: RuntimeShortcutCommand): Boolean = false
}

/**
 * Lightweight, zero-process-ownership bridge between any terminal UI view and
 * :terminal:runtime's IPC client, shortcuts, virtual keys and settings.
 */
class RuntimeEmulatorController(
    private val client: TerminalRuntimeClient,
    private val sink: TerminalSurfaceSink,
    val virtualKeys: RuntimeVirtualKeyEngine = RuntimeVirtualKeyEngine(),
    val shortcuts: RuntimeShortcutManager? = null,
    val settings: RuntimeTerminalSettingsStore? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var attachJob: Job? = null
    @Volatile var attachedSessionId: String? = null
        private set

    fun attach(sessionId: String, lastOutputSequence: Long = 0L) {
        detach()
        attachedSessionId = sessionId
        attachJob = scope.launch {
            runCatching { client.subscribe(sessionId, lastOutputSequence) }
            client.observeSessionEvents(sessionId).collect { event ->
                when (event) {
                    is TerminalRuntimeEvent.Output -> sink.onOutputBytes(event.bytes)
                    is TerminalRuntimeEvent.OutputGap -> sink.onOutputGap(event.firstAvailableSequence)
                    is TerminalRuntimeEvent.Exited -> sink.onSessionExited(event.exitCode)
                    is TerminalRuntimeEvent.StateChanged -> Unit
                    is TerminalRuntimeEvent.Disconnected -> Unit
                    is TerminalRuntimeEvent.CommandOutput -> Unit
                    is TerminalRuntimeEvent.CommandCompleted -> Unit
                }
            }
        }
    }

    fun detach() {
        val old = attachedSessionId
        attachedSessionId = null
        attachJob?.cancel()
        attachJob = null
        if (old != null) {
            scope.launch(Dispatchers.IO) { runCatching { client.unsubscribe(old) } }
        }
    }

    fun sendBytes(bytes: ByteArray) {
        val sessionId = attachedSessionId ?: return
        if (bytes.isEmpty()) return
        scope.launch(Dispatchers.IO) { runCatching { client.writeInput(sessionId, bytes) } }
    }

    fun sendText(text: String) {
        if (text.isNotEmpty()) sendBytes(text.toByteArray(Charsets.UTF_8))
    }

    fun pressVirtualKey(spec: VirtualKeySpec) {
        when (spec.key) {
            "CTRL" -> virtualKeys.toggleModifier(VirtualModifier.CTRL)
            "ALT" -> virtualKeys.toggleModifier(VirtualModifier.ALT)
            "SHIFT" -> virtualKeys.toggleModifier(VirtualModifier.SHIFT)
            "FN" -> virtualKeys.toggleModifier(VirtualModifier.FN)
            else -> sendBytes(virtualKeys.encode(spec))
        }
    }

    fun longPressVirtualModifier(modifier: VirtualModifier) {
        virtualKeys.toggleLockModifier(modifier)
    }

    fun handleHardwareKeyDown(event: KeyEvent): Boolean {
        val command = shortcuts?.resolve(event) ?: return false
        return sink.onShortcutTriggered(command)
    }

    fun resize(rows: Int, columns: Int, cellWidthPx: Int = 0, cellHeightPx: Int = 0) {
        val sessionId = attachedSessionId ?: return
        if (rows !in 2..300 || columns !in 2..500) return
        scope.launch(Dispatchers.IO) {
            runCatching { client.resize(sessionId, rows, columns, cellWidthPx, cellHeightPx) }
        }
    }

    fun signal(signal: Int) {
        val sessionId = attachedSessionId ?: return
        scope.launch(Dispatchers.IO) { runCatching { client.signal(sessionId, signal) } }
    }

    override fun close() {
        detach()
        scope.cancel()
    }
}