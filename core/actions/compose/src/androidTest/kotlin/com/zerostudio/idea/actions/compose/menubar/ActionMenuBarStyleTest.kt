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

        assertEquals(256.dp, style.popupWidth)
        assertEquals(224.dp, style.popupMinWidth)
        assertEquals(320.dp, style.popupMaxWidth)
        assertEquals(480.dp, style.popupMaxHeight)
        assertEquals(12.dp, style.popupWindowMargin)
        assertEquals(48.dp, style.itemMinHeight)
        assertEquals(48.dp, style.triggerMinHeight)
        assertEquals(16.dp, style.iconSize)
        assertEquals(13.sp, style.itemTextStyle?.fontSize)
        assertEquals(5.5.dp, style.triggerHorizontalPadding)
        assertEquals(true, style.popupDividerEnabled)
        assertEquals(false, style.menuBarDividerEnabled)
    }

    @Test
    fun desktopProfileUsesCanonicalPopupDimensions() {
        val style = ActionMenuBarStyle.Desktop

        assertEquals(280.dp, style.popupWidth)
        assertEquals(240.dp, style.popupMinWidth)
        assertEquals(360.dp, style.popupMaxWidth)
        assertEquals(560.dp, style.popupMaxHeight)
        assertEquals(16.dp, style.popupWindowMargin)
        assertEquals(style, ActionMenuBarStyle.Default)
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
        assertEquals(host.popupWindowMargin, resolved.popupWindowMargin)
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

    @Test
    fun popupGeometryKeepsCanonicalDimensionsAcrossWindowSizes() {
        val compact = ActionMenuBarStyle.Compact.resolveForWindow(360.dp, 800.dp)
        assertEquals(256.dp, compact.popupWidth)
        assertEquals(320.dp, compact.popupMaxWidth)
        assertEquals(480.dp, compact.popupMaxHeight)

        val large = ActionMenuBarStyle.Compact.resolveForWindow(1200.dp, 1000.dp)
        assertEquals(256.dp, large.popupWidth)
        assertEquals(320.dp, large.popupMaxWidth)
        assertEquals(480.dp, large.popupMaxHeight)
    }

    @Test
    fun popupGeometryShrinksOnlyWhenWindowCannotFitTheStandardSize() {
        val resolved = ActionMenuBarStyle.Compact.resolveForWindow(200.dp, 300.dp)

        assertEquals(176.dp, resolved.popupWidth)
        assertEquals(176.dp, resolved.popupMinWidth)
        assertEquals(176.dp, resolved.popupMaxWidth)
        assertEquals(276.dp, resolved.popupMaxHeight)
    }

    @Test
    fun explicitPopupDimensionsAreClampedToProfileAndWindowBounds() {
        val resolved = ActionMenuBarStyle.Compact.copy(
            popupWidth = 900.dp,
            popupMaxHeight = 900.dp,
        ).resolveForWindow(360.dp, 640.dp)

        assertEquals(320.dp, resolved.popupWidth)
        assertEquals(320.dp, resolved.popupMaxWidth)
        assertEquals(480.dp, resolved.popupMaxHeight)
    }

    @Test
    fun dividerOverridesAreIndependentAndInheritByDefault() {
        val base = ActionMenuBarStyle.Compact.copy(
            popupDividerEnabled = false,
            popupDividerVerticalSpacing = 7.dp,
            popupDividerHorizontalInset = 10.dp,
            menuBarDividerEnabled = true,
            menuBarDividerThickness = 2.dp,
            menuBarDividerHorizontalSpacing = 8.dp,
        )
        val resolved = ActionMenuBarStyleOverride(
            popupDividerEnabled = true,
            menuBarDividerEnabled = false,
            menuBarDividerVerticalInset = 5.dp,
        ).applyTo(base)

        assertEquals(true, resolved.popupDividerEnabled)
        assertEquals(7.dp, resolved.popupDividerVerticalSpacing)
        assertEquals(10.dp, resolved.popupDividerHorizontalInset)
        assertEquals(false, resolved.menuBarDividerEnabled)
        assertEquals(2.dp, resolved.menuBarDividerThickness)
        assertEquals(8.dp, resolved.menuBarDividerHorizontalSpacing)
        assertEquals(5.dp, resolved.menuBarDividerVerticalInset)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativePopupDividerSpacing() {
        ActionMenuBarStyle(popupDividerVerticalSpacing = (-1).dp)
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
