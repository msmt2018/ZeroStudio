package com.zerostudio.idea.qstiles.data.mapper

import com.zerostudio.idea.qstiles.data.model.TileLogEntity
import com.zerostudio.idea.qstiles.domain.model.TileLog

fun TileLogEntity.toDomain(): TileLog {
    return TileLog(
        id = id,
        tileId = tileId,
        command = command,
        output = output,
        isSuccess = isSuccess,
        executionMode = executionMode,
        timestamp = timestamp,
        durationMs = durationMs,
        errorType = errorType
    )
}