/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import androidx.annotation.MainThread
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App language selection.
 *
 * A null languageTag means "follow system". A non-null value is a validated BCP-47 tag.
 * AppCompatDelegate is the single platform-backed persistence and configuration authority.
 */
data class ComposeAppLocale internal constructor(
  val languageTag: String?,
) {
  val followsSystem: Boolean
    get() = languageTag == null
}

/**
 * Process-wide locale facade with no Activity or Context references.
 *
 * AppCompatDelegate persists the selection and applies the updated Resources configuration.
 * On supported Android versions it also synchronizes with Android's per-app language setting.
 * The hosting Activity must remain an AppCompatActivity for backward compatibility.
 */
object ComposeActivityLocaleController {

  private val mutableLocale = MutableStateFlow(readPlatformLocale())

  val locale: StateFlow<ComposeAppLocale> = mutableLocale.asStateFlow()

  /** Refresh after Activity creation to include changes made in system app-language settings. */
  @MainThread
  fun refreshFromPlatform(): ComposeAppLocale {
    return readPlatformLocale().also { mutableLocale.value = it }
  }

  /** Select the system language and clear the app-specific locale override. */
  @MainThread
  fun followSystem(): ComposeAppLocale = applyLocale(LocaleListCompat.getEmptyLocaleList())

  /** Select one validated BCP-47 language tag, for example "en", "zh-CN" or "pt-BR". */
  @MainThread
  fun setLanguageTag(languageTag: String): ComposeAppLocale {
    val normalizedTag = languageTag.trim()
    require(normalizedTag.isNotEmpty()) { "Language tag must not be blank" }
    val parsed = Locale.forLanguageTag(normalizedTag)
    require(parsed.language.isNotBlank() && parsed.language != "und") {
      "Invalid BCP-47 language tag: $languageTag"
    }
    require(parsed.toLanguageTag().equals(normalizedTag, ignoreCase = true)) {
      "Language tag must be a valid canonical BCP-47 tag: $languageTag"
    }
    return applyLocale(LocaleListCompat.forLanguageTags(parsed.toLanguageTag()))
  }

  @MainThread
  private fun applyLocale(locales: LocaleListCompat): ComposeAppLocale {
    AppCompatDelegate.setApplicationLocales(locales)
    return readPlatformLocale().also { mutableLocale.value = it }
  }

  private fun readPlatformLocale(): ComposeAppLocale {
    val locales = AppCompatDelegate.getApplicationLocales()
    val tags = locales.toLanguageTags().trim()
    return if (tags.isEmpty()) {
      ComposeAppLocale(languageTag = null)
    } else {
      val firstTag = Locale.forLanguageTag(tags.substringBefore(',')).toLanguageTag()
      ComposeAppLocale(languageTag = firstTag)
    }
  }
}
