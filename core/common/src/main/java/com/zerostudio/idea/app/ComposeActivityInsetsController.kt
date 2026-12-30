/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeGestures
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.safeGesturesPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding

/**
 * Read-only view of the platform insets exposed to every ComposeBaseActivity screen.
 *
 * Insets are not consumed or padded at the root. Each screen applies them at the correct
 * structural boundary (for example, Scaffold content or a bottom action bar), preventing
 * blanket safe-area padding and double consumption.
 */
@Stable
data class ComposeActivityInsetsState internal constructor(
  val safeDrawing: WindowInsets,
  val safeGestures: WindowInsets,
  val systemBars: WindowInsets,
  val displayCutout: WindowInsets,
  val ime: WindowInsets,
  val imeAnimationSource: WindowInsets,
  val imeAnimationTarget: WindowInsets,
  val isImeVisible: Boolean,
)

/** Available only below the ComposeBaseActivity root. */
val LocalComposeActivityInsets = staticCompositionLocalOf<ComposeActivityInsetsState> {
  error("LocalComposeActivityInsets is available only inside ComposeBaseActivity content")
}

/**
 * Compose-native insets coordinator.
 *
 * Foundation owns platform dispatch, inset consumption and synchronized IME animation.
 * This provider deliberately does not install a second ViewCompat listener or a competing
 * WindowInsetsAnimationCompat callback.
 */
object ComposeActivityInsetsController {

  @Composable
  internal fun Provide(content: @Composable () -> Unit) {
    val state = ComposeActivityInsetsState(
      safeDrawing = WindowInsets.safeDrawing,
      safeGestures = WindowInsets.safeGestures,
      systemBars = WindowInsets.systemBars,
      displayCutout = WindowInsets.displayCutout,
      ime = WindowInsets.ime,
      imeAnimationSource = WindowInsets.imeAnimationSource,
      imeAnimationTarget = WindowInsets.imeAnimationTarget,
      isImeVisible = WindowInsets.isImeVisible,
    )
    CompositionLocalProvider(LocalComposeActivityInsets provides state, content = content)
  }
}

/**
 * Explicit keyboard/focus actions for screens. No automatic focus clearing is performed:
 * navigation, editor and form screens have different focus-retention requirements.
 */
@Stable
class ComposeImeFocusController internal constructor(
  private val focusManager: FocusManager,
  private val hideKeyboard: () -> Unit,
) {
  fun hide() {
    hideKeyboard()
  }

  fun clearFocus(force: Boolean = false) {
    focusManager.clearFocus(force = force)
  }

  fun dismiss(clearFocus: Boolean = true, force: Boolean = false) {
    hideKeyboard()
    if (clearFocus) focusManager.clearFocus(force = force)
  }
}

@Composable
fun rememberComposeImeFocusController(): ComposeImeFocusController {
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  return androidx.compose.runtime.remember(focusManager, keyboardController) {
    ComposeImeFocusController(
      focusManager = focusManager,
      hideKeyboard = { keyboardController?.hide() },
    )
  }
}

/** Semantic wrappers keep screen-level inset choices discoverable and consistent. */
fun Modifier.activitySafeDrawingPadding(): Modifier = safeDrawingPadding()

fun Modifier.activitySafeGesturesPadding(): Modifier = safeGesturesPadding()

fun Modifier.activitySystemBarsPadding(): Modifier = systemBarsPadding()

fun Modifier.activityDisplayCutoutPadding(): Modifier = displayCutoutPadding()

fun Modifier.activityImePadding(): Modifier = imePadding()
