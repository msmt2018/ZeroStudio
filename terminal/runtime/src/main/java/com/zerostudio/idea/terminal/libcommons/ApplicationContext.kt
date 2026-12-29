package com.zerostudio.idea.terminal.libcommons

import android.app.Application

/**
 * Process-wide Application reference shared by the standalone terminal runtime
 * and legacy terminal compatibility helpers.
 *
 * The reference is assigned by [TerminalRuntimeBootstrap.attach] before runtime
 * initialization. Keeping it in terminal:runtime avoids a reverse dependency
 * from the runtime core to the legacy terminal:app module.
 */
@Volatile
var application: Application? = null
