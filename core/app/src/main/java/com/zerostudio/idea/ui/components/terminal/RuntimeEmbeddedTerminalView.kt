/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.components.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.system.OsConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.terminal.TerminalEmulator
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import com.zerostudio.idea.terminal.terminal.TerminalColors
import com.zerostudio.idea.terminal.terminal.TextStyle
import com.zerostudio.idea.terminal.view.TerminalView
import com.zerostudio.idea.terminal.view.TerminalViewClient
import java.io.Closeable
import java.io.OutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bridges a Runtime-owned PTY into the existing terminal emulator.
 * The emulator owns only its terminal parser and bounded byte queues. The PTY,
 * process, signals and process lifetime remain inside terminal:runtime.
 */
class RuntimeEmbeddedTerminalClient(
    context: Context,
    private val onSessionFinished: (Int) -> Unit = {},
) : TerminalSessionClient, TerminalViewClient, Closeable {
    private val appContext = context.applicationContext
    private val runtime = TerminalRuntimeClient(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val pendingInputBytes = AtomicLong(0L)
    private var inputChannel: Channel<ByteArray>? = null
    private var inputWriterJob: Job? = null

    @Volatile
    var terminalView: TerminalView? = null
        private set

    @Volatile
    private var session: TerminalSession? = null

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var processId: Int = 0

    @Volatile
    private var processGroupId: Int = 0

    @Volatile
    private var activeRootfsId: String? = null

    @Volatile
    private var activeBackendId: String? = null

    private var outputReader: PipedInputStream? = null
    private var outputWriter: PipedOutputStream? = null
    private var eventJob: Job? = null

    fun createBuildSession(rootfsId: String): RuntimeBuildSession {
        check(!closed.get()) { "RuntimeEmbeddedTerminalClient is closed" }
        return runtime.createBuildSession(RootfsId(rootfsId))
    }

    suspend fun startSession(
        rootfsId: String,
        backendId: String,
        rootAccessConfirmed: Boolean,
        environment: Map<String, String>,
        workingDirectory: String,
        rows: Int = 24,
        columns: Int = 80,
    ): TerminalSession {
        check(!closed.get()) { "RuntimeEmbeddedTerminalClient is closed" }
        check(session == null) { "An onboarding Runtime PTY session is already active" }
        val id = "onboarding-" + UUID.randomUUID().toString().replace("-", "")
        val started = runtime.startSession(
            TerminalSessionStartRequest(
                sessionId = id,
                rootfsId = rootfsId,
                arguments = emptyList(),
                environment = environment.map { (key, value) -> "$key=$value" },
                workingDirectory = workingDirectory,
                rows = rows,
                columns = columns,
                backendId = backendId,
                rootAccessConfirmed = rootAccessConfirmed,
            )
        )
        sessionId = started.sessionId
        processId = started.processId
        processGroupId = started.processGroupId
        activeRootfsId = rootfsId
        activeBackendId = backendId
        try {
            runtime.subscribe(started.sessionId, 0L)
            val pipeInput = PipedInputStream(256 * 1024)
            val pipeOutput = PipedOutputStream(pipeInput)
            outputReader = pipeInput
            outputWriter = pipeOutput

            val queuedInput = Channel<ByteArray>(Channel.UNLIMITED)
            inputChannel = queuedInput
            inputWriterJob = scope.launch {
                for (chunk in queuedInput) {
                    try {
                        runtime.writeInput(started.sessionId, chunk)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        queuedInput.close(failure)
                        while (true) {
                            val queued = queuedInput.tryReceive().getOrNull() ?: break
                            pendingInputBytes.addAndGet(-queued.size.toLong())
                        }
                        Log.e("RuntimeEmbeddedTerminal", "Unable to forward terminal input", failure)
                        break
                    } finally {
                        pendingInputBytes.addAndGet(-chunk.size.toLong())
                    }
                }
            }

            val inputAdapter = object : OutputStream() {
                override fun write(value: Int) {
                    write(byteArrayOf(value.toByte()), 0, 1)
                }

                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    if (length == 0) return
                    if (closed.get()) throw IOException("Terminal runtime client is closed")
                    if (offset < 0 || length < 0 || length > bytes.size - offset) {
                        throw IndexOutOfBoundsException("Invalid terminal input buffer range")
                    }
                    val queuedBytes = pendingInputBytes.addAndGet(length.toLong())
                    if (queuedBytes > MAX_PENDING_INPUT_BYTES) {
                        pendingInputBytes.addAndGet(-length.toLong())
                        throw IOException("Terminal input queue is full")
                    }
                    val chunk = bytes.copyOfRange(offset, offset + length)
                    val result = queuedInput.trySend(chunk)
                    if (result.isFailure) {
                        pendingInputBytes.addAndGet(-length.toLong())
                        throw IOException("Terminal runtime input channel is unavailable", result.exceptionOrNull())
                    }
                }
            }

            val externalControl = object : TerminalSession.ExternalPtyControl {
                override fun resize(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
                    scope.launch {
                        runCatching {
                            runtime.resize(started.sessionId, rows, columns, cellWidthPixels, cellHeightPixels)
                        }
                    }
                }

                override fun terminate() {
                    scope.launch {
                        runCatching { runtime.stopSession(started.sessionId) }
                    }
                }
            }

            val terminalSession = TerminalSession("", "/", emptyArray(), emptyArray(), null, this)
            session = terminalSession
            withContext(Dispatchers.Main.immediate) {
                terminalSession.initializeExternalEmulator(
                    columns,
                    rows,
                    0,
                    0,
                    started.processId,
                    pipeInput,
                    inputAdapter,
                    externalControl,
                )
            }

            eventJob = scope.launch {
                runtime.observeSessionEvents(started.sessionId).collect { event ->
                    when (event) {
                        is TerminalRuntimeEvent.Output -> {
                            pipeOutput.write(event.bytes)
                            pipeOutput.flush()
                        }
                        is TerminalRuntimeEvent.OutputGap -> {
                            val message = "\r\n[Runtime output gap; next sequence " +
                                event.firstAvailableSequence + "]\r\n"
                            pipeOutput.write(message.toByteArray(Charsets.UTF_8))
                            pipeOutput.flush()
                        }
                        is TerminalRuntimeEvent.Exited -> {
                            runCatching { pipeOutput.close() }
                            terminalSession.finishExternalSession(event.exitCode)
                        }
                        is TerminalRuntimeEvent.Disconnected -> {
                            val message = "\r\n[Terminal Runtime disconnected: " + event.message + "]\r\n"
                            runCatching {
                                pipeOutput.write(message.toByteArray(Charsets.UTF_8))
                                pipeOutput.flush()
                            }
                            runCatching { pipeOutput.close() }
                            terminalSession.finishExternalSession(125)
                        }
                        is TerminalRuntimeEvent.StateChanged,
                        is TerminalRuntimeEvent.CommandOutput,
                        is TerminalRuntimeEvent.CommandCompleted -> Unit
                    }
                }
            }
            return terminalSession
        } catch (failure: Throwable) {
            inputChannel?.close()
            inputWriterJob?.cancelAndJoin()
            inputChannel?.let(::discardQueuedInput)
            inputChannel = null
            inputWriterJob = null
            runCatching { runtime.stopSession(started.sessionId) }
            runCatching { runtime.unsubscribe(started.sessionId) }
            runCatching { outputWriter?.close() }
            runCatching { outputReader?.close() }
            session = null
            sessionId = null
            throw failure
        }
    }

    /**
     * Persists the running Runtime-owned PTY for TerminalUiController to attach,
     * then releases this onboarding emulator without stopping the remote process.
     */
    suspend fun handoffToTerminalUi(label: String): Boolean {
        val id = sessionId ?: return false
        val rootfsId = activeRootfsId ?: return false
        val backendId = activeBackendId ?: return false
        val pid = processId
        val pgid = processGroupId
        if (pid <= 0 || pgid <= 0 || session?.isRunning != true || closed.get()) return false

        val preferences = appContext.getSharedPreferences("terminal-ui-sessions", Context.MODE_PRIVATE)
        val persisted = withContext(Dispatchers.IO) {
            val existing = runCatching {
                JSONArray(preferences.getString(KEY_SESSIONS, null).orEmpty())
            }.getOrDefault(JSONArray())
            val merged = JSONArray()
            for (index in 0 until existing.length()) {
                val item = existing.optJSONObject(index) ?: continue
                if (item.optString("sessionId") != id) merged.put(item)
            }
            merged.put(
                JSONObject()
                    .put("sessionId", id)
                    .put("rootfsId", rootfsId)
                    .put("backendId", backendId)
                    .put("processId", pid)
                    .put("processGroupId", pgid)
                    .put("label", label.ifBlank { "Linux session" }),
            )
            preferences.edit().putString(KEY_SESSIONS, merged.toString()).commit()
        }
        if (!persisted || !closed.compareAndSet(false, true)) return false

        withContext(NonCancellable) {
            withContext(Dispatchers.Main.immediate) {
                session?.takeIf { it.isRunning }?.finishExternalSession(0)
            }
            withContext(Dispatchers.IO) {
                inputChannel?.close()
                withTimeoutOrNull(INPUT_DRAIN_TIMEOUT_MILLIS) { inputWriterJob?.join() }
                inputWriterJob?.cancelAndJoin()
                inputChannel?.let(::discardQueuedInput)
                inputChannel = null
                inputWriterJob = null
                runCatching { outputWriter?.close() }
                runCatching { outputReader?.close() }
                eventJob?.cancelAndJoin()
                runCatching { runtime.unsubscribe(id) }
                runtime.releaseSessionEvents(id)
                runtime.close()
                scope.cancel()
            }
        }
        session = null
        sessionId = null
        outputReader = null
        outputWriter = null
        eventJob = null
        return true
    }

    /**
     * Stops an onboarding PTY when it cannot be handed off, and releases every
     * client-side worker before the product screen starts a replacement session.
     */
    suspend fun closeAndStopSession() {
        if (!closed.compareAndSet(false, true)) return
        val id = sessionId
        withContext(NonCancellable + Dispatchers.IO) {
            inputChannel?.close()
            withTimeoutOrNull(INPUT_DRAIN_TIMEOUT_MILLIS) { inputWriterJob?.join() }
            inputWriterJob?.cancelAndJoin()
            inputChannel?.let(::discardQueuedInput)
            inputChannel = null
            inputWriterJob = null
            if (id != null) {
                runCatching { runtime.stopSession(id) }
            }
            withContext(Dispatchers.Main.immediate) {
                session?.takeIf { it.isRunning }?.finishExternalSession(125)
            }
            runCatching { outputWriter?.close() }
            runCatching { outputReader?.close() }
            eventJob?.cancelAndJoin()
            if (id != null) {
                runCatching { runtime.unsubscribe(id) }
                runtime.releaseSessionEvents(id)
            }
            runtime.close()
            scope.cancel()
        }
        session = null
        sessionId = null
        outputReader = null
        outputWriter = null
        eventJob = null
    }

    suspend fun pauseSession(): Boolean {
        val id = sessionId ?: return false
        runtime.signal(id, OsConstants.SIGSTOP)
        return true
    }

    suspend fun resumeSession(): Boolean {
        val id = sessionId ?: return false
        runtime.signal(id, OsConstants.SIGCONT)
        return true
    }

    fun writeInput(text: String): Boolean {
        val current = session ?: return false
        if (!current.isRunning || text.isEmpty()) return false
        val bytes = text.toByteArray(Charsets.UTF_8)
        current.write(bytes, 0, bytes.size)
        return true
    }

    override fun onTextChanged(changedSession: TerminalSession) {
        terminalView?.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession) = Unit

    override fun onSessionFinished(finishedSession: TerminalSession) {
        terminalView?.onScreenUpdated()
        onSessionFinished(finishedSession.exitStatus)
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val target = session ?: return
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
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
    override fun onColorsChanged(session: TerminalSession) { terminalView?.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) { terminalView?.invalidate() }
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) = Unit
    override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag, message, e) }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "Terminal session error", e) }

    override fun onScale(scale: Float): Float = scale.coerceIn(0.8f, 1.25f)

    override fun onSingleTapUp(e: MotionEvent) {
        val view = terminalView ?: return
        val inputManager = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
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

    fun attach(view: TerminalView, currentSession: TerminalSession) {
        terminalView = view
        view.setTerminalViewClient(this)
        if (view.currentSession !== currentSession) view.attachSession(currentSession)
        view.onScreenUpdated()
    }

    fun detach(view: TerminalView) {
        if (terminalView === view) terminalView = null
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val id = sessionId
        scope.launch {
            inputChannel?.close()
            withTimeoutOrNull(INPUT_DRAIN_TIMEOUT_MILLIS) { inputWriterJob?.join() }
            inputWriterJob?.cancelAndJoin()
            inputChannel?.let(::discardQueuedInput)
            inputChannel = null
            inputWriterJob = null
            if (id != null) {
                runCatching { runtime.stopSession(id) }
            }
            session?.takeIf { it.isRunning }?.let { current ->
                runCatching { current.finishExternalSession(125) }
            }
            // Close the bounded pipe before joining its collector. A collector
            // blocked by backpressure must be released by closing the pipe.
            runCatching { outputWriter?.close() }
            runCatching { outputReader?.close() }
            eventJob?.cancelAndJoin()
            if (id != null) {
                runCatching { runtime.unsubscribe(id) }
                runtime.releaseSessionEvents(id)
            }
            runtime.close()
            scope.cancel()
        }
    }

    private fun discardQueuedInput(channel: Channel<ByteArray>) {
        while (true) {
            val queued = channel.tryReceive().getOrNull() ?: return
            pendingInputBytes.addAndGet(-queued.size.toLong())
        }
    }

    private companion object {
        const val KEY_SESSIONS = "active_sessions"
        const val MAX_PENDING_INPUT_BYTES = 1024L * 1024L
        const val INPUT_DRAIN_TIMEOUT_MILLIS = 750L
    }
}

@Composable
fun RuntimeEmbeddedTerminalView(
    session: TerminalSession,
    client: RuntimeEmbeddedTerminalClient,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.background
    val foreground = MaterialTheme.colorScheme.onBackground
    val textSizePx = with(LocalDensity.current) { 12.sp.roundToPx() }
    var attachedView by remember { mutableStateOf<TerminalView?>(null) }
    val originalPalette = remember { TerminalColors.COLOR_SCHEME.mDefaultColors.copyOf() }

    SideEffect {
        val palette = TerminalColors.COLOR_SCHEME.mDefaultColors
        palette[TextStyle.COLOR_INDEX_BACKGROUND] = background.toArgb()
        palette[TextStyle.COLOR_INDEX_FOREGROUND] = foreground.toArgb()
        TerminalColors.COLOR_SCHEME.setCursorColorForBackground()
        attachedView?.mEmulator?.mColors?.reset()
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            TerminalView(viewContext, null).apply {
                setTextSize(textSizePx)
                isFocusable = true
                isFocusableInTouchMode = true
                setBackgroundColor(background.toArgb())
                client.attach(this, session)
                attachedView = this
                mEmulator?.mColors?.reset()
                onScreenUpdated()
            }
        },
        update = { view ->
            view.setBackgroundColor(background.toArgb())
            client.attach(view, session)
            attachedView = view
            view.mEmulator?.mColors?.reset()
            view.onScreenUpdated()
        },
    )

    DisposableEffect(client, session) {
        onDispose {
            val view = attachedView
            view?.let(client::detach)
            attachedView = null
            System.arraycopy(
                originalPalette,
                0,
                TerminalColors.COLOR_SCHEME.mDefaultColors,
                0,
                originalPalette.size,
            )
            view?.mEmulator?.mColors?.reset()
        }
    }
}
