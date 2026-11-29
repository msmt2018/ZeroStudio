package com.zerostudio.idea.settings.presentation.provider

import com.zerostudio.idea.settingsdsl.model.CustomSlot

/** Named custom-slot identifiers for the Backup & Restore screen. */
sealed class BackupScreenCustomSlots(id: String) : CustomSlot(id) {
    object GoogleSignIn : BackupScreenCustomSlots("google_sign_in")
    object LastBackupTime : BackupScreenCustomSlots("last_backup_time")
    object SchedulerStatus : BackupScreenCustomSlots("scheduler_status")
}
