package com.zerostudio.idea.terminal.runtime.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

internal object RuntimeNotificationFactory {
    const val DEPLOYMENT_CHANNEL_ID = "zerostudio_deployment_runtime"
    const val SESSION_CHANNEL_ID = "zerostudio_terminal_runtime"
    private const val NOTIFICATION_ACTIVITY_META_DATA = "com.zerostudio.idea.terminal.NOTIFICATION_ACTIVITY"

    fun ensureChannel(context: Context, channelId: String, name: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_LOW).apply {
                description = "ZeroStudio background Linux runtime status"
                setShowBadge(false)
            },
        )
    }

    fun build(
        context: Context,
        channelId: String,
        title: String,
        text: String,
        notificationId: Int,
    ): Notification {
        val configuredActivity = runCatching {
            context.packageManager
                .getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
                .metaData
                ?.getString(NOTIFICATION_ACTIVITY_META_DATA)
                ?.takeIf(String::isNotBlank)
        }.getOrNull()
        val defaultActivity = if (channelId == DEPLOYMENT_CHANNEL_ID) {
            "com.zerostudio.idea.activities.MainActivity"
        } else {
            "com.zerostudio.idea.activities.TerminalRuntimeActivity"
        }
        val targetActivity = configuredActivity ?: defaultActivity
        val action = if (channelId == DEPLOYMENT_CHANNEL_ID) {
            "com.zerostudio.idea.action.OPEN_DEPLOYMENT"
        } else {
            "com.zerostudio.idea.action.OPEN_TERMINAL"
        }
        val openGuideIntent = Intent().apply {
            component = ComponentName(context.packageName, targetActivity)
            this.action = action
            addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openGuideIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }
}
