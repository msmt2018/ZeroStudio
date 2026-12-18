/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.preferences

import com.zerostudio.idea.app.IDEApplication
import com.zerostudio.idea.resources.R

private const val KEY_CHANGELOG = "idepref_changelog"

val changelog =
  SimpleClickablePreference(
    key = KEY_CHANGELOG,
    title = R.string.pref_changelog,
    summary = R.string.idepref_changelog_summary,
  ) {
    IDEApplication.instance.showChangelog()
    true
  }
