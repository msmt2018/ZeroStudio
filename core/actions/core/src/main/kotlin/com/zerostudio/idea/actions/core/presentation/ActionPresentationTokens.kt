package com.zerostudio.idea.actions.core.presentation

import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import java.util.Collections

enum class ActionColorRole {
  PRIMARY,
  ON_PRIMARY,
  PRIMARY_CONTAINER,
  ON_PRIMARY_CONTAINER,
  SECONDARY,
  ON_SECONDARY,
  SECONDARY_CONTAINER,
  ON_SECONDARY_CONTAINER,
  SURFACE,
  ON_SURFACE,
  SURFACE_VARIANT,
  ON_SURFACE_VARIANT,
  OUTLINE,
  OUTLINE_VARIANT,
  ERROR,
  ON_ERROR,
  ERROR_CONTAINER,
  ON_ERROR_CONTAINER,
  INVERSE_SURFACE,
  INVERSE_ON_SURFACE,
  SCRIM,
}

sealed interface ActionColorToken {
  data class Semantic(val role: ActionColorRole) : ActionColorToken
  data class Argb(val value: Long) : ActionColorToken {
    init { require(value in 0x00000000L..0xFFFFFFFFL) }
  }
}

enum class ActionShapeKind { NONE, EXTRA_SMALL, SMALL, MEDIUM, LARGE, EXTRA_LARGE, FULL }
enum class ActionTextOverflow { CLIP, ELLIPSIS }
enum class ActionMotionEasing { STANDARD, EMPHASIZED, DECELERATE, ACCELERATE, LINEAR }

data class ActionLayoutTokens(
  val horizontalPaddingDp: Float = 16f,
  val verticalPaddingDp: Float = 8f,
  val contentSpacingDp: Float = 8f,
  val iconSizeDp: Float = 24f,
  val minWidthDp: Float = 0f,
  val maxWidthDp: Float? = null,
  val minHeightDp: Float = 48f,
  val minTouchTargetDp: Float = 48f,
) {
  init {
    listOf(horizontalPaddingDp, verticalPaddingDp, contentSpacingDp, iconSizeDp,
      minWidthDp, minHeightDp, minTouchTargetDp).forEach {
      require(it.isFinite() && it >= 0f)
    }
    require(maxWidthDp == null || (maxWidthDp.isFinite() && maxWidthDp >= minWidthDp))
    require(minHeightDp >= minTouchTargetDp || minTouchTargetDp == 0f) {
      "Minimum component height cannot be smaller than its required touch target"
    }
  }
}

data class ActionTypographyTokens(
  val fontFamilyKey: String? = null,
  val fontSizeSp: Float = 14f,
  val fontWeight: Int = 500,
  val letterSpacingSp: Float = 0f,
  val lineHeightSp: Float = 20f,
  val maxLines: Int = 1,
  val overflow: ActionTextOverflow = ActionTextOverflow.ELLIPSIS,
) {
  init {
    require(fontFamilyKey == null || fontFamilyKey.isNotBlank())
    require(fontSizeSp.isFinite() && fontSizeSp > 0f)
    require(fontWeight in 100..900 && fontWeight % 100 == 0)
    require(letterSpacingSp.isFinite())
    require(lineHeightSp.isFinite() && lineHeightSp > 0f)
    require(maxLines > 0)
  }
}

data class ActionColorTokens(
  val container: ActionColorToken = ActionColorToken.Semantic(ActionColorRole.SURFACE),
  val content: ActionColorToken = ActionColorToken.Semantic(ActionColorRole.ON_SURFACE),
  val disabledContainer: ActionColorToken? = null,
  val disabledContent: ActionColorToken? =
    ActionColorToken.Semantic(ActionColorRole.ON_SURFACE_VARIANT),
  val selectedContainer: ActionColorToken? =
    ActionColorToken.Semantic(ActionColorRole.SECONDARY_CONTAINER),
  val selectedContent: ActionColorToken? =
    ActionColorToken.Semantic(ActionColorRole.ON_SECONDARY_CONTAINER),
  val outline: ActionColorToken? = ActionColorToken.Semantic(ActionColorRole.OUTLINE_VARIANT),
)

data class ActionShapeTokens(
  val kind: ActionShapeKind = ActionShapeKind.MEDIUM,
  val cornerRadiusDp: Float = 12f,
  val borderWidthDp: Float = 0f,
  val elevationDp: Float = 0f,
) {
  init {
    require(cornerRadiusDp.isFinite() && cornerRadiusDp >= 0f)
    require(borderWidthDp.isFinite() && borderWidthDp >= 0f)
    require(elevationDp.isFinite() && elevationDp >= 0f)
  }
}

data class ActionMotionTokens(
  val enterDurationMillis: Int = 180,
  val exitDurationMillis: Int = 120,
  val pressDurationMillis: Int = 90,
  val easing: ActionMotionEasing = ActionMotionEasing.STANDARD,
  val springStiffness: Float = 400f,
  val springDampingRatio: Float = 0.85f,
) {
  init {
    require(enterDurationMillis >= 0 && exitDurationMillis >= 0 && pressDurationMillis >= 0)
    require(springStiffness.isFinite() && springStiffness > 0f)
    require(springDampingRatio.isFinite() && springDampingRatio > 0f)
  }

  fun reducedMotion(): ActionMotionTokens = copy(
    enterDurationMillis = 0,
    exitDurationMillis = 0,
    pressDurationMillis = 0,
  )
}

data class ActionStyleTokens(
  val layout: ActionLayoutTokens = ActionLayoutTokens(),
  val typography: ActionTypographyTokens = ActionTypographyTokens(),
  val colors: ActionColorTokens = ActionColorTokens(),
  val shape: ActionShapeTokens = ActionShapeTokens(),
  val motion: ActionMotionTokens = ActionMotionTokens(),
)

data class ActionPresentationOverride(
  val layout: ActionLayoutTokens? = null,
  val typography: ActionTypographyTokens? = null,
  val colors: ActionColorTokens? = null,
  val shape: ActionShapeTokens? = null,
  val motion: ActionMotionTokens? = null,
) {
  fun applyTo(base: ActionStyleTokens): ActionStyleTokens = base.copy(
    layout = layout ?: base.layout,
    typography = typography ?: base.typography,
    colors = colors ?: base.colors,
    shape = shape ?: base.shape,
    motion = motion ?: base.motion,
  )
}

/**
 * Immutable design-token set. Precedence is default -> surface -> presentation kind -> action
 * override. Renderers resolve tokens but never mutate this model.
 */
class ActionPresentationTokens(
  val defaults: ActionStyleTokens = ActionStyleTokens(),
  surfaceOverrides: Map<ActionSurface, ActionPresentationOverride> = emptyMap(),
  kindOverrides: Map<ActionPresentationKind, ActionPresentationOverride> = emptyMap(),
) {
  val surfaceOverrides: Map<ActionSurface, ActionPresentationOverride> =
    Collections.unmodifiableMap(LinkedHashMap(surfaceOverrides))
  val kindOverrides: Map<ActionPresentationKind, ActionPresentationOverride> =
    Collections.unmodifiableMap(LinkedHashMap(kindOverrides))

  fun resolve(
    surface: ActionSurface,
    kind: ActionPresentationKind,
    actionOverride: ActionPresentationOverride? = null,
    reducedMotion: Boolean = false,
  ): ActionStyleTokens {
    var resolved = surfaceOverrides[surface]?.applyTo(defaults) ?: defaults
    resolved = kindOverrides[kind]?.applyTo(resolved) ?: resolved
    resolved = actionOverride?.applyTo(resolved) ?: resolved
    return if (reducedMotion) resolved.copy(motion = resolved.motion.reducedMotion()) else resolved
  }

  companion object {
    /** Baseline values aligned with Material 3 semantics without importing Compose or Android. */
    fun material3Defaults(): ActionPresentationTokens {
      val defaults = ActionStyleTokens()
      return ActionPresentationTokens(
        defaults = defaults,
        surfaceOverrides = mapOf(
          ActionSurface.TOOLBAR to ActionPresentationOverride(
            layout = ActionLayoutTokens(
              horizontalPaddingDp = 8f,
              verticalPaddingDp = 4f,
              contentSpacingDp = 8f,
              iconSizeDp = 24f,
              minWidthDp = 40f,
              minHeightDp = 48f,
              minTouchTargetDp = 48f,
            ),
          ),
          ActionSurface.OVERFLOW_MENU to ActionPresentationOverride(
            layout = ActionLayoutTokens(
              horizontalPaddingDp = 12f,
              verticalPaddingDp = 8f,
              contentSpacingDp = 12f,
              iconSizeDp = 24f,
              minWidthDp = 48f,
              minHeightDp = 48f,
              minTouchTargetDp = 48f,
            ),
          ),
          ActionSurface.COMMAND_PALETTE to ActionPresentationOverride(
            layout = ActionLayoutTokens(
              horizontalPaddingDp = 16f,
              verticalPaddingDp = 10f,
              contentSpacingDp = 12f,
              iconSizeDp = 20f,
              minWidthDp = 0f,
              minHeightDp = 48f,
              minTouchTargetDp = 48f,
            ),
            typography = ActionTypographyTokens(fontSizeSp = 14f, lineHeightSp = 20f, maxLines = 2),
          ),
        ),
        kindOverrides = mapOf(
          ActionPresentationKind.ICON_BUTTON to ActionPresentationOverride(
            layout = ActionLayoutTokens(
              horizontalPaddingDp = 8f,
              verticalPaddingDp = 8f,
              contentSpacingDp = 0f,
              iconSizeDp = 24f,
              minWidthDp = 48f,
              minHeightDp = 48f,
              minTouchTargetDp = 48f,
            ),
          ),
          ActionPresentationKind.MENU_ITEM to ActionPresentationOverride(
            layout = ActionLayoutTokens(
              horizontalPaddingDp = 16f,
              verticalPaddingDp = 8f,
              contentSpacingDp = 12f,
              iconSizeDp = 24f,
              minWidthDp = 48f,
              minHeightDp = 48f,
              minTouchTargetDp = 48f,
            ),
          ),
        ),
      )
    }
  }
}
