package com.zerostudio.idea.actions.compose.menubar

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarStyle
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarStyleOverride
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionMenuBarStyleTest {
    @Test
    fun compactProfileUsesCompactBoundedPopupGeometry() {
        val style = ActionMenuBarStyle.Compact

        assertEquals(248.dp, style.popupWidth)
        assertEquals(224.dp, style.popupMinWidth)
        assertEquals(280.dp, style.popupMaxWidth)
        assertEquals(360.dp, style.popupMaxHeight)
        assertEquals(36.dp, style.itemMinHeight)
        assertEquals(28.dp, style.triggerMinHeight)
        assertEquals(16.dp, style.iconSize)
        assertEquals(13.sp, style.itemTextStyle?.fontSize)
    }

    @Test
    fun defaultProfileLeavesPopupWidthContentAdaptiveButBounded() {
        val style = ActionMenuBarStyle.Default

        assertEquals(null, style.popupWidth)
        assertEquals(232.dp, style.popupMinWidth)
        assertEquals(360.dp, style.popupMaxWidth)
        assertEquals(480.dp, style.popupMaxHeight)
    }

    @Test
    fun sparseMenuOverrideInheritsUnspecifiedHostTokens() {
        val host = ActionMenuBarStyle.Compact.copy(
            popupWidth = null,
            popupMaxHeight = 420.dp,
        )
        val override = ActionMenuBarStyleOverride(
            itemMinHeight = 32.dp,
            itemTextStyle = TextStyle(fontSize = 12.sp),
        )

        val resolved = override.applyTo(host)

        assertEquals(32.dp, resolved.itemMinHeight)
        assertEquals(12.sp, resolved.itemTextStyle?.fontSize)
        assertEquals(host.popupMinWidth, resolved.popupMinWidth)
        assertEquals(host.popupMaxWidth, resolved.popupMaxWidth)
        assertEquals(420.dp, resolved.popupMaxHeight)
        assertEquals(host.popupCornerRadius, resolved.popupCornerRadius)
    }

    @Test
    fun menuDefinitionStyleOverrideCanBeAppliedWithoutReplacingHostProfile() {
        val host = ActionMenuBarStyle.Compact
        val override = ActionMenuBarStyleOverride(
            popupWidth = 220.dp,
            triggerMinHeight = 26.dp,
        )

        val resolved = override.applyTo(host)

        assertEquals(220.dp, resolved.popupWidth)
        assertEquals(26.dp, resolved.triggerMinHeight)
        assertEquals(host.itemMinHeight, resolved.itemMinHeight)
        assertEquals(host.itemTextStyle, resolved.itemTextStyle)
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
