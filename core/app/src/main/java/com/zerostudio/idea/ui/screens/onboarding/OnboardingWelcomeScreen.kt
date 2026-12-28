/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import android.graphics.BitmapFactory
import android.util.Base64InputStream
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.SquircleProgressButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingWelcomeScreen(
  activeCapabilityCaption: String,
  onSelectCapability: (String) -> Unit,
  onTelemetry: (String) -> Unit,
  onNext: () -> Unit
) {
  val haptic = LocalHapticFeedback.current
  val parallax = LocalOnboardingParallax.current
  val transition = rememberInfiniteTransition(label = "welcome_hero")
  val floatY by transition.animateFloat(
    initialValue = 0f,
    targetValue = -10f,
    animationSpec = infiniteRepeatable(
      animation = tween(5000, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "welcome_float"
  )

  OnboardingScrollablePage(
    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 10.dp, bottom = 10.dp),
    footer = {
      Box(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        contentAlignment = Alignment.Center
      ) {
        SquircleProgressButton(
          currentStep = 0,
          width = 224.dp,
          text = "开始配置",
          contentDescriptionText = "开始配置，第 1 页共 5 页",
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry("ToggleOn")
            onNext()
          }
        )
      }
    }
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center
    ) {
      OnboardingWelcomeArtwork(
        modifier = Modifier
          .size(288.dp)
          .graphicsLayer {
            translationX = parallax.x * 0.35f
            translationY = floatY + parallax.y * 0.35f
          }
      )
      Spacer(Modifier.height(16.dp))
      Text(
        text = "欢迎",
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onSurface
      )
      Spacer(Modifier.height(8.dp))
      Text(
        text = "学习、构建、启动，一切尽在您的 Android 设备上。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 24.dp)
      )
      Spacer(Modifier.height(18.dp))

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        CapabilityPill("Kotlin & Gradle", Icons.Rounded.Code) {
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onTelemetry("SegmentTick")
          onSelectCapability("Kotlin & Gradle 构建引擎")
        }
        CapabilityPill("NDK & CMake", Icons.Rounded.Memory) {
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onTelemetry("SegmentTick")
          onSelectCapability("原生 NDK / CMake 编译链")
        }
        CapabilityPill("Zsh 终端", Icons.Rounded.Terminal) {
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          onTelemetry("SegmentTick")
          onSelectCapability("内置 Zsh 终端与 Git 环境")
        }
      }
      Spacer(Modifier.height(12.dp))
      Text(
        text = activeCapabilityCaption,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 20.dp)
      )
    }
  }
}

@Composable
private fun CapabilityPill(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit
) {
  LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
    Row(
      modifier = Modifier
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .defaultMinSize(minHeight = 48.dp)
        .padding(horizontal = 14.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
  }
}

@Composable
private fun OnboardingWelcomeArtwork(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null) {
    value = withContext(Dispatchers.IO) {
      runCatching {
        context.assets.open("onboarding/welcome_hero.png.b64").use { source ->
          Base64InputStream(source, android.util.Base64.DEFAULT).use { decoded ->
            BitmapFactory.decodeStream(decoded)?.asImageBitmap()
          }
        }
      }.getOrNull()
    }
  }

  if (bitmap != null) {
    Image(
      bitmap = bitmap!!,
      contentDescription = "ZeroStudio 3D 工作台插画",
      modifier = modifier
    )
  } else {
    Box(
      modifier = modifier.background(
        androidx.compose.ui.graphics.Brush.radialGradient(
          listOf(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.background)
        ),
        CircleShape
      ),
      contentAlignment = Alignment.Center
    ) {
      Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(84.dp), tint = MaterialTheme.colorScheme.primary)
    }
  }
}
