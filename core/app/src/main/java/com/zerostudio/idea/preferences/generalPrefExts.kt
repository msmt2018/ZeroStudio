/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.preferences

import androidx.core.content.ContextCompat
import androidx.preference.Preference
import com.zerostudio.idea.R
import com.zerostudio.idea.app.ComposeActivityLocaleController
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.repository.materials.JavaDecompilerRuntime
import com.zerostudio.idea.resources.R.drawable
import com.zerostudio.idea.resources.R.string
import com.zerostudio.idea.resources.localization.LocaleProvider
import kotlinx.parcelize.Parcelize

@Parcelize
class GeneralPreferencesScreen(
    override val key: String = "idepref_general",
    override val title: Int = string.title_general,
    override val summary: Int? = string.idepref_general_summary,
    override val children: List<IPreference> = mutableListOf(),
) : IPreferenceScreen() {

  init {
    addPreference(InterfaceConfig())
    addPreference(ProjectConfig())
    addPreference(TerminalConfig())
  }
}

@Parcelize
class InterfaceConfig(
    override val key: String = "idepref_general_interface",
    override val title: Int = string.title_interface,
    override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {

  init {
    addPreference(LocaleSelector())
    addPreference(DecompilerEngineSelector())
  }
}

@Parcelize
class ProjectConfig(
    override val key: String = "idepref_general_project",
    override val title: Int = R.string.idepref_general_projectConfig,
    override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {

  init {
    addPreference(OpenLastProject())
    addPreference(ConfirmProjectOpen())
    addPreference(TreeAutoExpandSingleChildPreference())
    addPreference(TreeRememberExpandedStatePreference())
  }
}

@Parcelize
class TerminalConfig(
    override val key: String = "idepref_general_terminal",
    override val title: Int = R.string.title_terminal,
    override val children: List<IPreference> = mutableListOf(),
) : IPreferenceGroup() {

  init {
    addPreference(UseSytemShell())
  }
}

@Parcelize
class LocaleSelector(
    override val key: String = GeneralPreferences.SELECTED_LOCALE,
    override val title: Int = R.string.idepref_general_localeSelector_title,
    override val summary: Int? = R.string.idepref_general_localeSelector_summary,
    override val icon: Int? = R.drawable.ic_translate,
) : SingleChoicePreference() {

  override fun getEntries(preference: Preference): Array<PreferenceChoices.Entry> {
    val context = preference.context
    val currentLocaleTag = ComposeActivityLocaleController.locale.value.languageTag
    val supportedLocales = LocaleProvider.SUPPORTED_LOCALES.keys.toList()
    return Array(supportedLocales.size + 1) { index ->
      if (index == 0) {
        PreferenceChoices.Entry(
            label = ContextCompat.getString(context, R.string.locale_system_default),
            _isChecked = currentLocaleTag == null,
            data = 0,
        )
      } else {
        val localeKey = supportedLocales[index - 1]
        val locale = LocaleProvider.getLocale(localeKey)!!
        PreferenceChoices.Entry(
            label = locale.getDisplayName(locale),
            _isChecked = currentLocaleTag == locale.toLanguageTag(),
            data = localeKey,
        )
      }
    }
  }

  override fun onChoiceConfirmed(
      preference: Preference,
      entry: PreferenceChoices.Entry?,
      position: Int,
  ) {
    val localeKey = entry?.data as? String
    if (localeKey == null) {
      ComposeActivityLocaleController.followSystem()
    } else {
      val locale = requireNotNull(LocaleProvider.getLocale(localeKey)) {
        "Unsupported application locale key: $localeKey"
      }
      ComposeActivityLocaleController.setLanguageTag(locale.toLanguageTag())
    }
  }
}

@Parcelize
class OpenLastProject(
    override val key: String = GeneralPreferences.OPEN_PROJECTS,
    override val title: Int = string.title_open_projects,
    override val summary: Int? = string.msg_open_projects,
    override val icon: Int? = drawable.ic_open_project,
) :
    SwitchPreference(
        setValue = { GeneralPreferences.autoOpenProjects = it },
        getValue = { GeneralPreferences.autoOpenProjects },
    ) {

  override fun onPreferenceChanged(preference: Preference, newValue: Any?): Boolean {
    GeneralPreferences.autoOpenProjects =
        newValue as Boolean? ?: GeneralPreferences.autoOpenProjects
    return true
  }
}

@Parcelize
class ConfirmProjectOpen(
    override val key: String = GeneralPreferences.CONFIRM_PROJECT_OPEN,
    override val title: Int = string.title_confirm_project_open,
    override val summary: Int? = string.msg_confirm_project_open,
    override val icon: Int? = drawable.ic_open_project,
) :
    SwitchPreference(
        setValue = { GeneralPreferences.confirmProjectOpen = it },
        getValue = { GeneralPreferences.confirmProjectOpen },
    ) {

  override fun onPreferenceChanged(preference: Preference, newValue: Any?): Boolean {
    GeneralPreferences.confirmProjectOpen =
        newValue as Boolean? ?: GeneralPreferences.confirmProjectOpen
    return true
  }
}

@Parcelize
class UseSytemShell(
    override val key: String = GeneralPreferences.TERMINAL_USE_SYSTEM_SHELL,
    override val title: Int = string.title_default_shell,
    override val summary: Int? = string.msg_default_shell,
    override val icon: Int? = drawable.ic_bash_commands,
) :
    SwitchPreference(
        setValue = { GeneralPreferences.useSystemShell = it },
        getValue = { GeneralPreferences.useSystemShell },
    ) {

  override fun onPreferenceChanged(preference: Preference, newValue: Any?): Boolean {
    GeneralPreferences.useSystemShell = newValue as Boolean? ?: GeneralPreferences.useSystemShell
    return true
  }
}

@Parcelize
class TreeAutoExpandSingleChildPreference(
    override val key: String = GeneralPreferences.TREE_AUTO_EXPAND_SINGLE_CHILD,
    override val title: Int = R.string.idepref_tree_auto_expand_single_child_title,
    override val summary: Int? = R.string.idepref_tree_auto_expand_single_child_summary,
    override val icon: Int? = drawable.ic_chevron_down,
) :
    SwitchPreference(
        setValue = { GeneralPreferences.treeAutoExpandSingleChild = it },
        getValue = { GeneralPreferences.treeAutoExpandSingleChild },
    ) {

  override fun onPreferenceChanged(preference: Preference, newValue: Any?): Boolean {
    GeneralPreferences.treeAutoExpandSingleChild =
        newValue as? Boolean ?: GeneralPreferences.treeAutoExpandSingleChild
    return true
  }
}

@Parcelize
class TreeRememberExpandedStatePreference(
    override val key: String = GeneralPreferences.TREE_REMEMBER_EXPANDED_STATE,
    override val title: Int = R.string.idepref_tree_remember_state_title,
    override val summary: Int? = R.string.idepref_tree_remember_state_summary,
    override val icon: Int? = drawable.ic_chevron_down,
) :
    SwitchPreference(
        setValue = { GeneralPreferences.treeRememberExpandedState = it },
        getValue = { GeneralPreferences.treeRememberExpandedState },
    ) {
  override fun onPreferenceChanged(preference: Preference, newValue: Any?): Boolean {
    GeneralPreferences.treeRememberExpandedState =
        newValue as? Boolean ?: GeneralPreferences.treeRememberExpandedState
    return true
  }
}


@Parcelize
class DecompilerEngineSelector(
    override val key: String = GeneralPreferences.DECOMPILER_ENGINE,
    override val title: Int = R.string.title_general,
    override val summary: Int? = R.string.idepref_general_summary,
    override val icon: Int? = R.drawable.ic_settings,
) : SingleChoicePreference() {
  override fun getEntries(preference: Preference): Array<PreferenceChoices.Entry> {
    val engines = listOf("vineflower", "fernflower", "jadx", "cfr")
        .filter(JavaDecompilerRuntime::isEngineAvailable)
    val savedEngine = GeneralPreferences.decompilerEngine
    val current = if (savedEngine in engines) savedEngine else JavaDecompilerRuntime.getDefaultEngine()
    return engines.map { e -> PreferenceChoices.Entry(label = e.uppercase(), _isChecked = current == e, data = e) }.toTypedArray()
  }

  override fun onChoiceConfirmed(preference: Preference, entry: PreferenceChoices.Entry?, position: Int) {
    GeneralPreferences.decompilerEngine = entry?.data as? String ?: "vineflower"
  }
}
