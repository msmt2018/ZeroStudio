package com.zerostudio.idea.qstiles.domain.executor

import com.zerostudio.idea.qstiles.domain.model.TileErrorType

data class CommandResult(
    val output: String,
    val isSuccess: Boolean,
    val errorType: TileErrorType,
    val durationMs: Long
)
