package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionMenuPopupPositionProviderTest {
    @Test
    fun rootMenuAlignsToLogicalStartInLtrAndRtl() {
        val anchor = IntRect(left = 700, top = 40, right = 780, bottom = 80)
        val window = IntSize(width = 1_000, height = 800)
        val popup = IntSize(width = 240, height = 300)

        val ltr = RootMenuPopupPositionProvider.calculatePosition(
            anchorBounds = anchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        val rtl = RootMenuPopupPositionProvider.calculatePosition(
            anchorBounds = anchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Rtl,
            popupContentSize = popup,
        )

        assertEquals(IntOffset(700, 80), ltr)
        assertEquals(IntOffset(540, 80), rtl)
    }

    @Test
    fun childMenuFlipsToOppositeSideWhenForwardSideDoesNotFit() {
        val rightEdgeAnchor = IntRect(left = 900, top = 120, right = 980, bottom = 160)
        val leftEdgeAnchor = IntRect(left = 20, top = 120, right = 100, bottom = 160)
        val window = IntSize(width = 1_000, height = 800)
        val popup = IntSize(width = 220, height = 260)

        val ltr = CascadingPopupPositionProvider.calculatePosition(
            anchorBounds = rightEdgeAnchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        val rtl = CascadingPopupPositionProvider.calculatePosition(
            anchorBounds = leftEdgeAnchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Rtl,
            popupContentSize = popup,
        )

        assertEquals(IntOffset(680, 120), ltr)
        assertEquals(IntOffset(100, 120), rtl)
    }

    @Test
    fun childMenuUsesLogicalForwardSideWhenSpaceIsAvailable() {
        val anchor = IntRect(left = 300, top = 200, right = 360, bottom = 240)
        val window = IntSize(width = 1_000, height = 800)
        val popup = IntSize(width = 200, height = 260)

        val ltr = CascadingPopupPositionProvider.calculatePosition(
            anchorBounds = anchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        val rtl = CascadingPopupPositionProvider.calculatePosition(
            anchorBounds = anchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Rtl,
            popupContentSize = popup,
        )

        assertEquals(IntOffset(360, 200), ltr)
        assertEquals(IntOffset(100, 200), rtl)
    }

    @Test
    fun popupVerticalPositionIsClampedToWindow() {
        val anchor = IntRect(left = 10, top = 760, right = 90, bottom = 790)
        val window = IntSize(width = 500, height = 800)
        val popup = IntSize(width = 220, height = 300)

        val position = CascadingPopupPositionProvider.calculatePosition(
            anchorBounds = anchor,
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )

        assertEquals(IntOffset(90, 500), position)
    }
}
