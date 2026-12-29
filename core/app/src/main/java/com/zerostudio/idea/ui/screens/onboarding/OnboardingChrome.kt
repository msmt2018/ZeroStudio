/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.screens.onboarding

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.zerostudio.idea.common.compose.components.LiquidGlassLevel
import com.zerostudio.idea.common.compose.components.LiquidGlassSurface
import com.zerostudio.idea.common.compose.components.ZeroStudioHazeProvider
import com.zerostudio.idea.common.compose.components.zeroStudioHazeSource
import com.zerostudio.idea.common.compose.theme.ZeroStudioVisualTokens
import dev.chrisbanes.haze.HazeState

internal val LocalOnboardingParallax = staticCompositionLocalOf { Offset.Zero }

@Composable
private fun rememberOnboardingParallax(): Offset {
  val context = LocalContext.current
  var target by remember { mutableStateOf(Offset.Zero) }
  DisposableEffect(context) {
    val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    if (manager == null || sensor == null) {
      onDispose { }
    } else {
      val listener = object : SensorEventListener {
        private val rotationMatrix = FloatArray(9)
        private val orientation = FloatArray(3)

        override fun onSensorChanged(event: SensorEvent) {
          SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
          SensorManager.getOrientation(rotationMatrix, orientation)
          val max = ZeroStudioVisualTokens.maxParallaxPx
          target = Offset(
            x = (-orientation[2] / 0.65f).coerceIn(-1f, 1f) * max,
            y = (orientation[1] / 0.65f).coerceIn(-1f, 1f) * max
          )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
      }
      manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
      onDispose { manager.unregisterListener(listener) }
    }
  }
  return animateOffsetAsState(targetValue = target, animationSpec = spring(), label = "onboarding_parallax").value
}

@Composable
fun OnboardingAmbientBackground(
  pageIndex: Int,
  darkTheme: Boolean,
  hazeState: HazeState,
  content: @Composable BoxScope.() -> Unit
) {
  val palette = ZeroStudioVisualTokens.onboardingPalette(pageIndex, darkTheme)
  val parallax = rememberOnboardingParallax()
  val orbTransition = rememberInfiniteTransition(label = "onboarding_orb_breathing")
  val primaryOrbScale by orbTransition.animateFloat(
    initialValue = 0.94f,
    targetValue = 1.06f,
    animationSpec = infiniteRepeatable(
      animation = tween(7_200, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "primary_orb_breathing"
  )
  val secondaryOrbScale by orbTransition.animateFloat(
    initialValue = 1.04f,
    targetValue = 0.96f,
    animationSpec = infiniteRepeatable(
      animation = tween(9_100, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse
    ),
    label = "secondary_orb_breathing"
  )
  ZeroStudioHazeProvider(state = hazeState) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(palette.surface)
        .zeroStudioHazeSource(hazeState)
    ) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        palette.orbs.forEachIndexed { index, orb ->
          val breathingScale = if (index % 2 == 0) primaryOrbScale else secondaryOrbScale
          val radius = orb.diameter.toPx() / 2f * breathingScale
          val alignedX = when (orb.alignment) {
            Alignment.TopStart, Alignment.BottomStart -> radius
            Alignment.TopEnd, Alignment.BottomEnd, Alignment.CenterEnd -> size.width - radius
            else -> size.width / 2f
          }
          val alignedY = when (orb.alignment) {
            Alignment.TopStart, Alignment.TopEnd -> radius
            Alignment.BottomStart, Alignment.BottomEnd -> size.height - radius
            else -> size.height / 2f
          }
          val parallaxFactor = 0.20f + index * 0.14f
          val center = Offset(
            (orb.centerXFraction?.times(size.width) ?: alignedX) + orb.offsetX.toPx() + parallax.x * parallaxFactor,
            (orb.centerYFraction?.times(size.height) ?: alignedY) + orb.offsetY.toPx() + parallax.y * parallaxFactor
          )
          drawCircle(
            brush = Brush.radialGradient(
              colorStops = arrayOf(
                0f to orb.color,
                0.45f to orb.color.copy(alpha = orb.color.alpha * 0.55f),
                0.78f to orb.color.copy(alpha = orb.color.alpha * 0.15f),
                1f to Color.Transparent
              ),
              center = center,
              radius = radius
            ),
            radius = radius,
            center = center
          )
        }
      }
      CompositionLocalProvider(
        LocalOnboardingParallax provides parallax,
        LocalContentColor provides MaterialTheme.colorScheme.onSurface
      ) {
        content()
      }
    }
  }
}

@Composable
fun OnboardingHeader(
  stepText: String,
  hapticLabel: String,
  darkTheme: Boolean,
  onThemeToggle: () -> Unit,
  onTelemetry: (String) -> Unit,
  modifier: Modifier = Modifier
) {
  val haptic = LocalHapticFeedback.current
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    LiquidGlassSurface(
      level = LiquidGlassLevel.PILL,
      shape = CircleShape,
      modifier = Modifier.padding(vertical = 2.dp)
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Box(
          Modifier
            .size(8.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
        )
        Text(stepText, style = MaterialTheme.typography.labelSmall)
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
        Row(
          modifier = Modifier
            .clip(CircleShape)
            .clickable {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onTelemetry("TextHandleMove")
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
          Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(hapticLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      LiquidGlassSurface(level = LiquidGlassLevel.PILL, shape = CircleShape) {
        IconButton(
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onTelemetry(if (darkTheme) "ToggleOff" else "ToggleOn")
            onThemeToggle()
          },
          modifier = Modifier.size(40.dp)
        ) {
          Icon(
            imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
            contentDescription = "切换深浅色主题",
            tint = MaterialTheme.colorScheme.onSurface
          )
        }
      }
    }
  }
}
