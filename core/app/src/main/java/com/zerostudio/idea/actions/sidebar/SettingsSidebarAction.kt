/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.actions.sidebar

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.zerostudio.idea.R
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.requireContext
import com.zerostudio.idea.activities.SettingActivity
import kotlin.reflect.KClass

/**
 * Opens the application settings Activity from the editor sidebar.
 */
class SettingsSidebarAction(context: Context, override val order: Int) : AbstractSidebarAction() {

  override val id: String = "ide.editor.sidebar.settings"

  override val fragmentClass: KClass<out Fragment>? = null

  init {
    label = context.getString(R.string.ide_settings)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_settings)
  }

  override suspend fun execAction(data: ActionData): Any {
    val context = data.requireContext()
    return context.startActivity(Intent(context, SettingActivity::class.java))
  }
}
