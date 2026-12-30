package com.zerostudio.idea.actions.compose.menubar.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Per-menu presentation contract. Every value is overridable by a menu contribution;
 * null colors and text styles inherit from the active Material theme.
 */
data class ActionMenuBarStyle(
    val triggerHorizontalPadding: Dp = 8.dp,
    val triggerVerticalPadding: Dp = 3.dp,
    val triggerMinHeight: Dp = 32.dp,
    val triggerCornerRadius: Dp = 8.dp,
    val menuSpacing: Dp = 2.dp,
    val triggerTextStyle: TextStyle? = null,
    val triggerSelectedContainer: Color? = null,
    val triggerSelectedContent: Color? = null,
    val triggerContainer: Color? = null,
    val triggerContent: Color? = null,
    val popupContainerColor: Color? = null,
    val popupContentColor: Color? = null,
    val itemContentColor: Color? = null,
    val secondaryContentColor: Color? = null,
    val dividerColor: Color? = null,
    val groupContentColor: Color? = null,
    val popupWidth: Dp? = null,
    val popupMinWidth: Dp = 232.dp,
    val popupMaxWidth: Dp = 360.dp,
    val popupMaxHeight: Dp = 480.dp,
    val popupHorizontalPadding: Dp = 0.dp,
    val popupVerticalPadding: Dp = 4.dp,
    val popupCornerRadius: Dp = 12.dp,
    val popupElevation: Dp = 6.dp,
    val itemMinHeight: Dp = 40.dp,
    val itemHorizontalPadding: Dp = 14.dp,
    val itemVerticalPadding: Dp = 4.dp,
    val itemTextStyle: TextStyle? = null,
    val secondaryTextStyle: TextStyle? = null,
    val groupTextStyle: TextStyle? = null,
    val dividerThickness: Dp = 1.dp,
    val iconSize: Dp = 18.dp,
    val iconTextSpacing: Dp = 10.dp,
    val groupHorizontalPadding: Dp = 16.dp,
    val groupVerticalPadding: Dp = 6.dp,
) {
    init {
        require(triggerHorizontalPadding >= 0.dp)
        require(triggerVerticalPadding >= 0.dp)
        require(triggerMinHeight > 0.dp)
        require(triggerCornerRadius >= 0.dp)
        require(menuSpacing >= 0.dp)
        require(popupWidth == null || popupWidth > 0.dp)
        require(popupMinWidth >= 0.dp)
        require(popupMaxWidth >= popupMinWidth)
        require(popupMaxHeight > 0.dp)
        require(popupHorizontalPadding >= 0.dp)
        require(popupVerticalPadding >= 0.dp)
        require(popupCornerRadius >= 0.dp)
        require(popupElevation >= 0.dp)
        require(itemMinHeight > 0.dp)
        require(itemHorizontalPadding >= 0.dp)
        require(itemVerticalPadding >= 0.dp)
        require(dividerThickness > 0.dp)
        require(iconSize > 0.dp)
        require(iconTextSpacing >= 0.dp)
        require(groupHorizontalPadding >= 0.dp)
        require(groupVerticalPadding >= 0.dp)
    }

    companion object {
        val Compact = ActionMenuBarStyle(
            triggerHorizontalPadding = 8.dp,
            triggerVerticalPadding = 2.dp,
            triggerMinHeight = 30.dp,
            triggerCornerRadius = 8.dp,
            menuSpacing = 2.dp,
            popupWidth = 292.dp,
            popupMinWidth = 248.dp,
            popupMaxWidth = 320.dp,
            popupMaxHeight = 440.dp,
            popupCornerRadius = 12.dp,
            itemMinHeight = 48.dp,
            itemHorizontalPadding = 16.dp,
        )

        val Default = ActionMenuBarStyle()
    }
}
