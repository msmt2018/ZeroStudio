package com.zerostudio.idea.terminal.runtime.api

import kotlinx.coroutines.flow.Flow

enum class RuntimeSignal { HUP, INT, QUIT, KILL, TERM, STOP, CONT, WINCH }

data class PtySize(
    val rows: Int,
    val columns: Int,
    val pixelWidth: Int = 0,
    val pixelHeight: Int = 0,
) {
    init {
        require(rows in 2..300 && columns in 2..500)
        require(pixelWidth >= 0 && pixelHeight >= 0)
    }
}

sealed interface PtyEvent {
    data class Output(val sequence: Long, val bytes: ByteArray) : PtyEvent
    data class OutputGap(val firstAvailableSequence: Long) : PtyEvent
    data class Closed(val exitStatus: Int?) : PtyEvent
    data class Error(val code: String, val message: String) : PtyEvent
}

interface RuntimePtyHandle {
    val sessionId: RuntimeSessionId
    val events: Flow<PtyEvent>
    suspend fun attach(lastOutputSequence: Long = 0L)
    suspend fun detach()
    suspend fun write(bytes: ByteArray)
    suspend fun resize(size: PtySize)
    suspend fun signal(signal: RuntimeSignal)
    suspend fun close()
}

interface RuntimePtyController {
    /**
     * Creates a client-side PTY attachment for a session already created by
     * RuntimeSessionManager. It does not create a Linux process.
     */
    suspend fun create(sessionId: RuntimeSessionId, size: PtySize): RuntimePtyHandle
    suspend fun attach(sessionId: RuntimeSessionId, lastOutputSequence: Long = 0L): RuntimePtyHandle
    suspend fun close(sessionId: RuntimeSessionId)
}
