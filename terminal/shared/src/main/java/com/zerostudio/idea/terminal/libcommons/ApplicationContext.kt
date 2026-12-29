package com.zerostudio.idea.terminal.libcommons

import android.app.Activity
import android.app.Application
import java.lang.ref.WeakReference

/**
 * Process-wide Android application and foreground-activity references shared by
 * the terminal runtime and its host applications.
 *
 * The application reference is owned by terminal:shared so runtime code does
 * not depend on the legacy terminal:app UI module.
 */
@JvmField
@Volatile
var application: Application? = null

@Volatile
var currentActivity = WeakReference<Activity?>(null)
