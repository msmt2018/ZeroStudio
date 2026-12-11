package com.zerostudio.idea.actions.core.presentation

import com.zerostudio.idea.actions.core.definition.ActionText
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPresentationTokensTest {
  @Test
  fun resolvesDefaultSurfaceThenComponentThenActionOverride() {
    val definition = ActionDefinition(
      id = ActionId("editor.undo"),
      providerId = ActionProviderId("editor.core"),
      title = ActionText("editor.undo", "Undo"),
      presentationKind = ActionPresentationKind.ICON_BUTTON,
      presentationOverride = ActionPresentationOverride(
        layout = ActionLayoutTokens(
          horizontalPaddingDp = 3f,
          verticalPaddingDp = 2f,
          contentSpacingDp = 0f,
          iconSizeDp = 20f,
          minWidthDp = 44f,
          minHeightDp = 48f,
          minTouchTargetDp = 48f,
        ),
      ),
    )
    val tokens = ActionPresentationTokens.material3Defaults()

    val resolved = ActionPresentationResolver.resolve(
      definition,
      ActionSurface.TOOLBAR,
      tokens,
    )

    assertEquals(3f, resolved.layout.horizontalPaddingDp)
    assertEquals(20f, resolved.layout.iconSizeDp)
    assertEquals(48f, resolved.layout.minTouchTargetDp)
  }

  @Test
  fun reducedMotionRemovesAllTimeBasedTransitions() {
    val tokens = ActionPresentationTokens.material3Defaults()
    val definition = ActionDefinition(
      id = ActionId("editor.copy"),
      providerId = ActionProviderId("editor.core"),
      title = ActionText("editor.copy", "Copy"),
      presentationKind = ActionPresentationKind.MENU_ITEM,
    )

    val resolved = ActionPresentationResolver.resolve(
      definition,
      ActionSurface.OVERFLOW_MENU,
      tokens,
      reducedMotion = true,
    )

    assertEquals(0, resolved.motion.enterDurationMillis)
    assertEquals(0, resolved.motion.exitDurationMillis)
    assertEquals(0, resolved.motion.pressDurationMillis)
  }

  @Test
  fun tokenMapsAreDefensivelyCopiedAndImmutable() {
    val mutable = linkedMapOf(
      ActionSurface.TOOLBAR to ActionPresentationOverride(
        layout = ActionLayoutTokens(horizontalPaddingDp = 5f),
      )
    )
    val tokens = ActionPresentationTokens(surfaceOverrides = mutable)
    mutable.clear()

    assertTrue(ActionSurface.TOOLBAR in tokens.surfaceOverrides)
    assertThrows(UnsupportedOperationException::class.java) {
      (tokens.surfaceOverrides as MutableMap).clear()
    }
  }

  @Test
  fun invalidTouchTargetAndTypographyValuesAreRejected() {
    assertThrows(IllegalArgumentException::class.java) {
      ActionLayoutTokens(minHeightDp = 32f, minTouchTargetDp = 48f)
    }
    assertThrows(IllegalArgumentException::class.java) {
      ActionTypographyTokens(fontWeight = 450)
    }
  }
}
