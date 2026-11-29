package com.zerostudio.idea.settings.domain.model

import android.content.IntentSender

sealed class DriveAuthEvent {
    data class ConsentRequired(val intentSender: IntentSender) : DriveAuthEvent()
}