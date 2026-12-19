package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.R
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent
import com.zerostudio.idea.ui.compose.glass.ZeroStudioGlassSurface
import dev.chrisbanes.haze.HazeState

@Composable
internal fun OnboardingWelcomeScreen(
    hazeState: HazeState,
    darkTheme: Boolean,
    onToggleDarkTheme: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 640.dp) {
        Column(
            Modifier.fillMaxSize().padding(top = 8.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 1.dp,
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Code, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Haptic Ready", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onToggleDarkTheme) {
                    Icon(if (darkTheme) Icons.Rounded.WbSunny else Icons.Rounded.DarkMode, contentDescription = "切换明暗主题")
                }
            }
            Box(Modifier.fillMaxWidth().height(270.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(270.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)),
                )
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.onboarding_hero),
                    contentDescription = "ZeroStudio 3D Android 开发者与代码云端工作台",
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("欢迎", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                "学习、构建、启动，一切尽在您的 Android 设备上。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            ZeroStudioGlassSurface(hazeState, Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WelcomeFeature(Icons.Rounded.Code, "Kotlin & Gradle")
                    WelcomeFeature(Icons.Rounded.Memory, "NDK & CMake")
                    WelcomeFeature(Icons.Rounded.Terminal, "Zsh 终端")
                }
            }
        }
    }
}

@Composable
private fun WelcomeFeature(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}
