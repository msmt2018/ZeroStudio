package com.zerostudio.idea.actions.compose.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalHapticFeedback
import com.zerostudio.idea.actions.compose.haptics.ActionHapticFeedback
import com.zerostudio.idea.actions.compose.haptics.ActionHapticSettings
import com.zerostudio.idea.actions.compose.haptics.LocalActionHapticFeedback
import com.zerostudio.idea.actions.compose.interaction.ActionMotionPolicy
import com.zerostudio.idea.actions.compose.interaction.rememberSystemAnimationsEnabled
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.presentation.ActionColorRole
import com.zerostudio.idea.actions.core.presentation.ActionColorToken
import com.zerostudio.idea.actions.core.presentation.ActionPresentationResolver
import com.zerostudio.idea.actions.core.presentation.ActionPresentationTokens
import com.zerostudio.idea.actions.core.presentation.ActionShapeKind
import com.zerostudio.idea.actions.core.presentation.ActionStyleTokens
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle

/**
 * Compose boundary for the renderer-neutral Action design tokens.
 *
 * Applications may replace the token set at any subtree. The resolver applies the documented
 * default -> surface -> presentation-kind -> action override precedence before a component reads
 * its style. No ActionDefinition or Core state is mutated by the renderer.
 */
private val LocalActionPresentationTokens =
    staticCompositionLocalOf { ActionPresentationTokens.material3Defaults() }

private val LocalActionReducedMotion = staticCompositionLocalOf { false }
private val LocalActionProgressStyle = staticCompositionLocalOf { ActionProgressStyle.LINEAR }
private val LocalActionFeedbackColors = staticCompositionLocalOf<ActionFeedbackColors?> { null }

/**
 * Provides Action presentation tokens and host-scoped interaction policies.
 *
 * [reducedMotion] is an explicit host override. When [respectSystemMotion] is true, Android's
 * animator-duration setting can additionally disable nonessential motion. Haptic settings are
 * applied only to Action-originated semantic feedback; Material/platform behavior remains native.
 */
@Composable
fun ActionTheme(
    tokens: ActionPresentationTokens = ActionPresentationTokens.material3Defaults(),
    reducedMotion: Boolean = false,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    content: @Composable () -> Unit,
) {
    ActionTheme(
        tokens = tokens,
        reducedMotion = reducedMotion,
        respectSystemMotion = true,
        hapticSettings = ActionHapticSettings(),
        progressStyle = progressStyle,
        feedbackColors = feedbackColors,
        content = content,
    )
}

/**
 * Configurable ActionTheme overload. The original three-parameter signature is retained so
 * existing positional and trailing-lambda callers remain source-compatible.
 */
@Composable
fun ActionTheme(
    tokens: ActionPresentationTokens,
    reducedMotion: Boolean,
    respectSystemMotion: Boolean,
    hapticSettings: ActionHapticSettings,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    content: @Composable () -> Unit,
) {
    val systemAnimationsEnabled = rememberSystemAnimationsEnabled()
    val resolvedReducedMotion = ActionMotionPolicy.resolveReducedMotion(
        hostReducedMotion = reducedMotion,
        respectSystemMotion = respectSystemMotion,
        systemAnimationsEnabled = systemAnimationsEnabled,
    )
    val platformHaptics = LocalHapticFeedback.current
    val actionHaptics = remember(platformHaptics, hapticSettings) {
        ActionHapticFeedback(platformHaptics, hapticSettings)
    }

    CompositionLocalProvider(
        LocalActionPresentationTokens provides tokens,
        LocalActionReducedMotion provides resolvedReducedMotion,
        LocalActionProgressStyle provides progressStyle,
        LocalActionFeedbackColors provides feedbackColors,
        LocalActionHapticFeedback provides actionHaptics,
        content = content,
    )
}

@Composable
internal fun actionProgressStyle(): ActionProgressStyle = LocalActionProgressStyle.current

@Composable
internal fun actionFeedbackColorsOverride(): ActionFeedbackColors? = LocalActionFeedbackColors.current

@Composable
internal fun actionReducedMotionEnabled(): Boolean = LocalActionReducedMotion.current

@Composable
internal fun actionStyle(
    definition: ActionDefinition,
    surface: ActionSurface,
): ActionStyleTokens = ActionPresentationResolver.resolve(
    definition = definition,
    surface = surface,
    tokens = LocalActionPresentationTokens.current,
    reducedMotion = LocalActionReducedMotion.current,
)

@Composable
internal fun ActionColorToken.toComposeColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return when (this) {
        is ActionColorToken.Argb -> Color(value.toInt())
        is ActionColorToken.Semantic -> when (role) {
            ActionColorRole.PRIMARY -> scheme.primary
            ActionColorRole.ON_PRIMARY -> scheme.onPrimary
            ActionColorRole.PRIMARY_CONTAINER -> scheme.primaryContainer
            ActionColorRole.ON_PRIMARY_CONTAINER -> scheme.onPrimaryContainer
            ActionColorRole.SECONDARY -> scheme.secondary
            ActionColorRole.ON_SECONDARY -> scheme.onSecondary
            ActionColorRole.SECONDARY_CONTAINER -> scheme.secondaryContainer
            ActionColorRole.ON_SECONDARY_CONTAINER -> scheme.onSecondaryContainer
            ActionColorRole.SURFACE -> scheme.surface
            ActionColorRole.ON_SURFACE -> scheme.onSurface
            ActionColorRole.SURFACE_VARIANT -> scheme.surfaceVariant
            ActionColorRole.ON_SURFACE_VARIANT -> scheme.onSurfaceVariant
            ActionColorRole.OUTLINE -> scheme.outline
            ActionColorRole.OUTLINE_VARIANT -> scheme.outlineVariant
            ActionColorRole.ERROR -> scheme.error
            ActionColorRole.ON_ERROR -> scheme.onError
            ActionColorRole.ERROR_CONTAINER -> scheme.errorContainer
            ActionColorRole.ON_ERROR_CONTAINER -> scheme.onErrorContainer
            ActionColorRole.INVERSE_SURFACE -> scheme.inverseSurface
            ActionColorRole.INVERSE_ON_SURFACE -> scheme.inverseOnSurface
            ActionColorRole.SCRIM -> scheme.scrim
        }
    }
}

@Composable
internal fun ActionStyleTokens.toTextStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(
    fontSize = typography.fontSizeSp.sp,
    fontWeight = FontWeight(typography.fontWeight),
    letterSpacing = typography.letterSpacingSp.sp,
    lineHeight = typography.lineHeightSp.sp,
)

@Composable
internal fun ActionStyleTokens.toShape(): Shape = when (shape.kind) {
    ActionShapeKind.NONE -> RectangleShape
    ActionShapeKind.EXTRA_SMALL -> MaterialTheme.shapes.extraSmall
    ActionShapeKind.SMALL -> MaterialTheme.shapes.small
    ActionShapeKind.MEDIUM -> MaterialTheme.shapes.medium
    ActionShapeKind.LARGE -> MaterialTheme.shapes.large
    ActionShapeKind.EXTRA_LARGE -> MaterialTheme.shapes.extraLarge
    ActionShapeKind.FULL -> CircleShape
}.let { resolved ->
    if (shape.kind == ActionShapeKind.NONE || shape.kind == ActionShapeKind.FULL) resolved
    else RoundedCornerShape(shape.cornerRadiusDp.dp)
}

internal fun com.zerostudio.idea.actions.core.presentation.ActionTextOverflow.toComposeOverflow(): TextOverflow =
    when (this) {
        com.zerostudio.idea.actions.core.presentation.ActionTextOverflow.CLIP -> TextOverflow.Clip
        com.zerostudio.idea.actions.core.presentation.ActionTextOverflow.ELLIPSIS -> TextOverflow.Ellipsis
    }
