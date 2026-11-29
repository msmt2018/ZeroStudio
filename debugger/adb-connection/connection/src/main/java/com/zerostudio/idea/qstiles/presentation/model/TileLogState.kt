package com.zerostudio.idea.qstiles.presentation.model

import com.zerostudio.idea.qstiles.domain.model.TileLog

data class TileLogsState(
    val logs: List<TileLog> = emptyList(),
    val totalExecutions: Int = 0,
    val successRate: Float = 0f
)