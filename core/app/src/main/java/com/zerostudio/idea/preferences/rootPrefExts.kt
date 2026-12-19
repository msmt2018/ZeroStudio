/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.preferences

import android.content.Intent
import androidx.preference.Preference
import com.zerostudio.idea.R
import com.zerostudio.idea.activities.SdkManagerActivity
import com.zerostudio.idea.resources.R.string
import kotlinx.parcelize.Parcelize

internal fun IDEPreferences.addRootPreferences() {
  addPreference(ConfigurationPreferences())
  addPreference(PrivacyPreferences())
  addPreference(DeveloperOptionsPreferences())
  addPreference(AboutPreferences())
}

@Parcelize
class ConfigurationPreferences(
  override val key: String = "idepref_configure",
  override val title: Int = string.configure,
  override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {
  init {
    addPreference(GeneralPreferencesScreen())
    addPreference(EditorPreferencesScreen())
    addPreference(ProjectSettingPreferencesScreen())
    addPreference(BuildAndRunPreferences())
    addPreference(SdkManagerPreference())
  }
}

@Parcelize
class ProjectSettingPreferencesScreen(
  override val key: String = "idepref_general_project",
  override val title: Int = R.string.title_settings_projects,
  override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {
  init { addPreference(TemplateBasicSettingsScreen()) }
}

@Parcelize
class SdkManagerPreference(
  override val key: String = "idepref_sdk_manager",
  override val title: Int = R.string.sdk_manager,
  override val summary: Int? = R.string.sdk_manager_summary,
  override val icon: Int? = R.drawable.ic_tools_android_build_sdkmanager,
) : SimplePreference() {
  override fun onPreferenceClick(preference: Preference): Boolean {
    preference.context.startActivity(Intent(preference.context, SdkManagerActivity::class.java))
    return true
  }
}

@Parcelize
class PrivacyPreferences(
  override val key: String = "idepref_privacy",
  override val title: Int = string.title_privacy,
  override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {
  init { addPreference(StatPreferencesScreen()) }
}

@Parcelize
class DeveloperOptionsPreferences(
  override val key: String = "idepref_devOpts",
  override val title: Int = string.title_developer_options,
  override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {
  init { addPreference(DeveloperOptionsScreen()) }
}

@Parcelize
class AboutPreferences(
  override val key: String = "idepref_category_about",
  override val title: Int = string.about,
  override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {
  init { addPreference(changelog) }
}
