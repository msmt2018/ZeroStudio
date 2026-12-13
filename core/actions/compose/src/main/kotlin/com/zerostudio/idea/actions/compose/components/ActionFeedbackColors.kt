package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.zerostudio.idea.actions.core.result.ActionMessage

enum class ActionFeedbackStatus { IDLE, QUEUED, RUNNING, INFO, SUCCESS, PARTIAL_SUCCESS, WARNING, ERROR, CANCELLED }

data class ActionFeedbackColors(
    val success: Color,
    val warning: Color,
    val error: Color,
    val info: Color,
    val neutral: Color,
) {
    fun colorFor(status: ActionFeedbackStatus): Color = when (status) {
        ActionFeedbackStatus.SUCCESS -> success
        ActionFeedbackStatus.WARNING, ActionFeedbackStatus.PARTIAL_SUCCESS -> warning
        ActionFeedbackStatus.ERROR -> error
        ActionFeedbackStatus.INFO, ActionFeedbackStatus.RUNNING -> info
        ActionFeedbackStatus.IDLE, ActionFeedbackStatus.QUEUED, ActionFeedbackStatus.CANCELLED -> neutral
    }
    fun containerColorFor(status: ActionFeedbackStatus): Color = colorFor(status).copy(alpha = 0.12f)
}

@Composable
fun actionFeedbackColors(
    success: Color? = null,
    warning: Color? = null,
    error: Color? = null,
    info: Color? = null,
    neutral: Color? = null,
): ActionFeedbackColors {
    val dark = isSystemInDarkTheme()
    val scheme = MaterialTheme.colorScheme
    return ActionFeedbackColors(
        success = success ?: if (dark) Color(0xFF81C784) else Color(0xFF2E7D32),
        warning = warning ?: if (dark) Color(0xFFFFD54F) else Color(0xFF8A5A00),
        error = error ?: scheme.error,
        info = info ?: scheme.primary,
        neutral = neutral ?: scheme.onSurfaceVariant,
    )
}

fun ActionMessage.Severity.toFeedbackStatus(): ActionFeedbackStatus = when (this) {
    ActionMessage.Severity.INFO -> ActionFeedbackStatus.INFO
    ActionMessage.Severity.SUCCESS -> ActionFeedbackStatus.SUCCESS
    ActionMessage.Severity.WARNING -> ActionFeedbackStatus.WARNING
    ActionMessage.Severity.ERROR -> ActionFeedbackStatus.ERROR
}
