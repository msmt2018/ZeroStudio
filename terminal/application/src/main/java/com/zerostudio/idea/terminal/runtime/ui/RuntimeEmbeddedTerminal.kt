/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.terminal.runtime.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.media.MediaPlayer
import android.content.res.Configuration
import android.content.res.Resources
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSnapshot
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildTask
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.terminal.TerminalEmulator
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import com.zerostudio.idea.terminal.terminal.TerminalColors
import com.zerostudio.idea.terminal.terminal.TextStyle
import com.zerostudio.idea.terminal.view.TerminalView
import com.zerostudio.idea.terminal.view.TerminalViewClient
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.SpecialButton
import com.zerostudio.idea.terminal.ui.screens.terminal.virtualkeys.VirtualKeysView
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bridges a Runtime-owned PTY into the existing terminal emulator.
 * The emulator owns only its terminal parser and bounded byte queues. The PTY,
 * process, signals and process lifetime remain inside terminal:runtime.
 */
class RuntimeEmbeddedTerminalClient(
    context: Context,
    private val onHardwareKey: (Int, KeyEvent, TerminalSession) -> Boolean = { _, _, _ -> false },
    private val onSessionFinished: (Int) -> Unit = {},
) : TerminalSessionClient, TerminalViewClient, Closeable {
    private val appContext = context.applicationContext
    private val runtime = TerminalRuntimeClient(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)
    private val lifecycleMutex = Mutex()
    private val activeMediaPlayers = ConcurrentHashMap.newKeySet<MediaPlayer>()

    @Volatile
    var terminalView: TerminalView? = null
        private set

    @Volatile
    private var session: TerminalSession? = null

    @Volatile
    private var virtualKeysView: VirtualKeysView? = null

    @Volatile
    private var sessionId: String? = null

    private var outputReader: PipedInputStream? = null
    private var outputWriter: PipedOutputStream? = null
    private var eventJob: Job? = null

    fun createBuildSession(rootfsId: String): RuntimeBuildSession {
        check(!closed.get()) { "RuntimeEmbeddedTerminalClient is closed" }
        require(rootfsId.isNotBlank()) { "Rootfs ID must not be blank" }
        val buildRuntime = TerminalRuntimeClient(appContext)
        return OwnedRuntimeBuildSession(buildRuntime.createBuildSession(RootfsId(rootfsId)), buildRuntime)
    }

    suspend fun startSession(
        rootfsId: String,
        backendId: String,
        rootAccessConfirmed: Boolean,
        environment: Map<String, String>,
        workingDirectory: String,
        rows: Int = 24,
        columns: Int = 80,
    ): TerminalSession = lifecycleMutex.withLock {
        check(!closed.get()) { "RuntimeEmbeddedTerminalClient is closed" }
        check(session == null) { "An onboarding Runtime PTY session is already active" }
        val id = "onboarding-" + UUID.randomUUID().toString().replace("-", "")
        try {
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
            check(!closed.get()) { "RuntimeEmbeddedTerminalClient was closed while starting the session" }
            runtime.subscribe(started.sessionId, 0L)
            val pipeInput = PipedInputStream(256 * 1024)
            val pipeOutput = PipedOutputStream(pipeInput)
            outputReader = pipeInput
            outputWriter = pipeOutput

            val inputAdapter = object : OutputStream() {
                override fun write(value: Int) {
                    write(byteArrayOf(value.toByte()), 0, 1)
                }

                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    var cursor = offset
                    val end = offset + length
                    while (cursor < end) {
                        val count = minOf(16 * 1024, end - cursor)
                        val chunk = bytes.copyOfRange(cursor, cursor + count)
                        runBlocking(Dispatchers.IO) {
                            runtime.writeInput(started.sessionId, chunk)
                        }
                        cursor += count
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
                try {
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    Log.e("RuntimeEmbeddedTerminal", "Runtime session event stream failed", failure)
                    runCatching { pipeOutput.close() }
                    terminalSession.finishExternalSession(125)
                    withContext(NonCancellable) {
                        runCatching { runtime.stopSession(started.sessionId) }
                    }
                }
            }
            return terminalSession
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                runCatching { runtime.stopSession(id) }
                runCatching { runtime.unsubscribe(id) }
                runCatching { outputWriter?.close() }
                runCatching { outputReader?.close() }
                session = null
                sessionId = null
            }
            throw failure
        }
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

    override fun onBell(session: TerminalSession) {
        if (!Settings.bell || closed.get()) return
        scope.launch {
            runCatching {
                val bellFile = File(appContext.cacheDir, "terminal-bell.oga")
                if (!bellFile.isFile || bellFile.length() == 0L) {
                    appContext.assets.open("bell.oga").use { input ->
                        bellFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    if (closed.get()) return@withContext
                    val player = MediaPlayer()
                    activeMediaPlayers.add(player)
                    val releasePlayer = {
                        if (activeMediaPlayers.remove(player)) {
                            runCatching { player.release() }
                        }
                    }
                    player.setOnCompletionListener { releasePlayer() }
                    player.setOnErrorListener { _, _, _ ->
                        releasePlayer()
                        true
                    }
                    player.setOnPreparedListener { prepared ->
                        if (closed.get()) releasePlayer() else prepared.start()
                    }
                    try {
                        player.setDataSource(bellFile.absolutePath)
                        player.prepareAsync()
                    } catch (failure: Throwable) {
                        releasePlayer()
                        throw failure
                    }
                }
            }.onFailure { failure ->
                Log.w("RuntimeEmbeddedTerminal", "Unable to play terminal bell", failure)
            }
        }
    }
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

    override fun onScale(scale: Float): Float {
        val fontScale = scale.coerceIn(11f, 45f)
        terminalView?.setTextSize(fontScale.toInt())
        return fontScale
    }

    private val isHardwareKeyboardConnected: Boolean
        get() = Resources.getSystem().configuration.keyboard != Configuration.KEYBOARD_NOKEYS

    override fun onSingleTapUp(e: MotionEvent) {
        if (isHardwareKeyboardConnected && Settings.hide_soft_keyboard_if_hwd) return
        val view = terminalView ?: return
        val inputManager = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        view.post {
            view.requestFocus()
            inputManager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = Settings.input_mode != 1
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = true
    override fun isTerminalViewSelected(): Boolean = true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean =
        onHardwareKey(keyCode, e, session)
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false
    override fun readControlKey(): Boolean =
        virtualKeysView?.readSpecialButton(SpecialButton.CTRL, true) == true

    override fun readAltKey(): Boolean =
        virtualKeysView?.readSpecialButton(SpecialButton.ALT, true) == true

    override fun readShiftKey(): Boolean =
        virtualKeysView?.readSpecialButton(SpecialButton.SHIFT, true) == true

    override fun readFnKey(): Boolean =
        virtualKeysView?.readSpecialButton(SpecialButton.FN, true) == true
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false
    override fun onEmulatorSet() {
        terminalView?.setTerminalCursorBlinkerState(true, true)
    }

    fun attachVirtualKeys(view: VirtualKeysView?) {
        virtualKeysView = view
    }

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
        terminalView = null
        virtualKeysView = null

        // Release local backpressure first. The event collector may be blocked
        // writing into the bounded pipe while the emulator is not consuming it.
        // Closing both ends makes that write fail and allows cancellation to join.
        runCatching { outputWriter?.close() }
        runCatching { outputReader?.close() }
        scope.launch {
            lifecycleMutex.withLock {
                // Resolve the session ID after acquiring the lifecycle lock: a start
                // operation may have completed while close() was waiting for it.
                val activeSessionId = sessionId
                // A start operation may have installed its pipes after close()
                // first observed null references. Repeat the idempotent close
                // while holding the lifecycle lock before joining the collector.
                runCatching { outputWriter?.close() }
                runCatching { outputReader?.close() }

                eventJob?.cancelAndJoin()
                eventJob = null

                val currentSession = session
                var inputReaderStopped = runCatching {
                    currentSession?.awaitInputReaderTermination(2_000L) ?: true
                }.getOrDefault(false)
                if (!inputReaderStopped) {
                    Log.w("RuntimeEmbeddedTerminal", "Terminal input reader did not stop after pipe closure; stopping Runtime session")
                    if (activeSessionId != null) runCatching { runtime.stopSession(activeSessionId) }
                    runCatching { outputReader?.close() }
                    inputReaderStopped = runCatching {
                        currentSession?.awaitInputReaderTermination(2_000L) ?: true
                    }.getOrDefault(false)
                }

                // The exit gate dispatches only after the input reader's finally
                // block has recorded EOF. Join that reader first so the exit message
                // is guaranteed to be enqueued before crossing the main-looper barrier.
                if (currentSession != null) {
                    runCatching { currentSession.finishExternalSession(125) }
                }
                if (inputReaderStopped) {
                    withContext(Dispatchers.Main.immediate) { Unit }
                } else {
                    Log.w("RuntimeEmbeddedTerminal", "Terminal cleanup message is deferred because the input reader is still alive")
                }
                val ioWorkersStopped = runCatching {
                    currentSession?.awaitIoTermination(2_000L) ?: true
                }.getOrDefault(false)
                if (!ioWorkersStopped) {
                    Log.w("RuntimeEmbeddedTerminal", "Terminal I/O workers did not stop within the shutdown timeout")
                }

                withContext(Dispatchers.Main.immediate) {
                    activeMediaPlayers.toList().forEach { player ->
                        if (activeMediaPlayers.remove(player)) {
                            runCatching { player.release() }
                        }
                    }
                }

                if (activeSessionId != null) {
                    runCatching { runtime.stopSession(activeSessionId) }
                    runCatching { runtime.unsubscribe(activeSessionId) }
                    runtime.releaseSessionEvents(activeSessionId)
                }
                if (!ioWorkersStopped) {
                    inputReaderStopped = runCatching {
                        currentSession?.awaitInputReaderTermination(2_000L) ?: true
                    }.getOrDefault(false)
                    if (inputReaderStopped && currentSession != null) {
                        runCatching { currentSession.finishExternalSession(125) }
                        withContext(Dispatchers.Main.immediate) { Unit }
                    }
                    val stoppedAfterRuntimeStop = runCatching {
                        currentSession?.awaitIoTermination(2_000L) ?: true
                    }.getOrDefault(false)
                    if (!stoppedAfterRuntimeStop) {
                        Log.e("RuntimeEmbeddedTerminal", "Terminal I/O workers remained alive after Runtime shutdown")
                    }
                }

                session = null
                sessionId = null
                outputReader = null
                outputWriter = null
                runtime.close()
                scope.cancel()
            }
        }
    }
}

private class OwnedRuntimeBuildSession(
    private val delegate: RuntimeBuildSession,
    private val runtimeClient: TerminalRuntimeClient,
) : RuntimeBuildSession {
    override val snapshot = delegate.snapshot
    override val events: Flow<com.zerostudio.idea.terminal.runtime.command.RuntimeBuildEvent> = delegate.events

    override suspend fun run(tasks: List<RuntimeBuildTask>): RuntimeBuildSnapshot = delegate.run(tasks)

    override suspend fun cancel() = delegate.cancel()

    override fun close() {
        delegate.close()
        runtimeClient.close()
    }
}

@Composable
fun RuntimeEmbeddedTerminalView(
    session: TerminalSession,
    client: RuntimeEmbeddedTerminalClient,
    fontSizeDp: Float = 12f,
    customFontName: String = "",
    backgroundImageVisible: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.background
    val foreground = MaterialTheme.colorScheme.onBackground
    val textSizePx = with(LocalDensity.current) { fontSizeDp.dp.roundToPx() }
    val context = LocalContext.current
    val customTypeface = remember(customFontName) {
        val fontFile = File(context.filesDir, "font.ttf")
        if (customFontName.isNotBlank() && fontFile.isFile && fontFile.canRead()) {
            runCatching { Typeface.createFromFile(fontFile) }.getOrDefault(Typeface.MONOSPACE)
        } else {
            Typeface.MONOSPACE
        }
    }
    var attachedView by remember { mutableStateOf<TerminalView?>(null) }
    val originalPalette = remember { TerminalColors.COLOR_SCHEME.mDefaultColors.copyOf() }

    SideEffect {
        val palette = TerminalColors.COLOR_SCHEME.mDefaultColors
        palette[TextStyle.COLOR_INDEX_BACKGROUND] = if (backgroundImageVisible) {
            android.graphics.Color.TRANSPARENT
        } else {
            background.toArgb()
        }
        palette[TextStyle.COLOR_INDEX_FOREGROUND] = foreground.toArgb()
        TerminalColors.COLOR_SCHEME.setCursorColorForBackground()
        attachedView?.apply {
            setTextSize(textSizePx)
            setTypeface(customTypeface)
            mEmulator?.mColors?.reset()
            onScreenUpdated()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            TerminalView(viewContext, null).apply {
                setTextSize(textSizePx)
                setTypeface(customTypeface)
                isFocusable = true
                isFocusableInTouchMode = true
                setBackgroundColor(if (backgroundImageVisible) android.graphics.Color.TRANSPARENT else background.toArgb())
                client.attach(this, session)
                attachedView = this
                mEmulator?.mColors?.reset()
                onScreenUpdated()
            }
        },
        update = { view ->
            view.setTextSize(textSizePx)
            view.setTypeface(customTypeface)
            view.setBackgroundColor(if (backgroundImageVisible) android.graphics.Color.TRANSPARENT else background.toArgb())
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
