package com.zerostudio.idea.actions.compose.menubar

import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionMenuBarStyleTest {
    @Test
    fun compactProfileUsesBoundedPopupGeometry() {
        val style = ActionMenuBarStyle.Compact

        assertEquals(292.dp, style.popupWidth)
        assertEquals(248.dp, style.popupMinWidth)
        assertEquals(320.dp, style.popupMaxWidth)
        assertEquals(440.dp, style.popupMaxHeight)
        assertEquals(48.dp, style.itemMinHeight)
        assertEquals(30.dp, style.triggerMinHeight)
    }

    @Test
    fun defaultProfileLeavesPopupWidthContentAdaptiveButBounded() {
        val style = ActionMenuBarStyle.Default

        assertEquals(null, style.popupWidth)
        assertEquals(232.dp, style.popupMinWidth)
        assertEquals(360.dp, style.popupMaxWidth)
        assertEquals(480.dp, style.popupMaxHeight)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMaximumWidthSmallerThanMinimumWidth() {
        ActionMenuBarStyle(
            popupMinWidth = 320.dp,
            popupMaxWidth = 240.dp,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositivePopupHeight() {
        ActionMenuBarStyle(popupMaxHeight = 0.dp)
    }
}
