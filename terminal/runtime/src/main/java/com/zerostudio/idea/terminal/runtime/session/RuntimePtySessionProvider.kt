package com.zerostudio.idea.terminal.runtime.session

import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId

/**
 * Narrow bridge used by the PTY attachment layer. Implementations expose only
 * already-running interactive processes; this contract cannot launch a process.
 */
interface RuntimePtySessionProvider {
    fun bindPtyController(controller: RuntimePtyController)
    suspend fun requirePtyProcess(sessionId: RuntimeSessionId): RuntimePtySessionProcess
    suspend fun cancelFromPtyController(sessionId: RuntimeSessionId)
}
