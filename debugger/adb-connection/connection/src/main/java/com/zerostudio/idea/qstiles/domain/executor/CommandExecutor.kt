package com.zerostudio.idea.qstiles.domain.executor

interface CommandExecutor {
    suspend fun execute(command: String): CommandResult
}
