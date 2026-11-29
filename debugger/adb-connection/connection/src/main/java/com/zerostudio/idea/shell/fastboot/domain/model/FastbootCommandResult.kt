package com.zerostudio.idea.shell.fastboot.domain.model

import com.zerostudio.idea.fastboot.ResponseStatus

data class FastbootCommandResult(
    val command: String,
    val status: ResponseStatus,
    val data: String,
    val timestamp: Long = System.currentTimeMillis()
)
