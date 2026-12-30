package com.zerostudio.idea.actions.compose.menubar.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Complete immutable presentation profile for one Actions menu surface.
 *
 * A host supplies the baseline profile. A menu may either replace that profile with [style]
 * or provide [ActionMenuBarStyleOverride] to override only selected tokens.
 */
data class ActionMenuBarStyle(
    val triggerHorizontalPadding: Dp = 6.5.dp,
    val triggerVerticalPadding: Dp = 3.dp,
    val triggerMinHeight: Dp = 48.dp,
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
    val popupDividerEnabled: Boolean = true,
    val popupDividerVerticalSpacing: Dp = 4.dp,
    val popupDividerHorizontalInset: Dp = 0.dp,
    val menuBarDividerEnabled: Boolean = false,
    val menuBarDividerColor: Color? = null,
    val menuBarDividerThickness: Dp = 1.dp,
    val menuBarDividerHorizontalSpacing: Dp = 6.dp,
    val menuBarDividerVerticalInset: Dp = 12.dp,
    val groupContentColor: Color? = null,
    val popupWidth: Dp? = 280.dp,
    val popupMinWidth: Dp = 240.dp,
    val popupMaxWidth: Dp = 360.dp,
    val popupMaxHeight: Dp = 560.dp,
    val popupWindowMargin: Dp = 16.dp,
    val popupHorizontalPadding: Dp = 0.dp,
    val popupVerticalPadding: Dp = 4.dp,
    val popupCornerRadius: Dp = 12.dp,
    val popupElevation: Dp = 6.dp,
    val itemMinHeight: Dp = 48.dp,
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
        require(popupWindowMargin >= 0.dp)
        require(popupHorizontalPadding >= 0.dp)
        require(popupVerticalPadding >= 0.dp)
        require(popupCornerRadius >= 0.dp)
        require(popupElevation >= 0.dp)
        require(itemMinHeight > 0.dp)
        require(itemHorizontalPadding >= 0.dp)
        require(itemVerticalPadding >= 0.dp)
        require(dividerThickness > 0.dp)
        require(popupDividerVerticalSpacing >= 0.dp)
        require(popupDividerHorizontalInset >= 0.dp)
        require(menuBarDividerThickness > 0.dp)
        require(menuBarDividerHorizontalSpacing >= 0.dp)
        require(menuBarDividerVerticalInset >= 0.dp)
        require(iconSize > 0.dp)
        require(iconTextSpacing >= 0.dp)
        require(groupHorizontalPadding >= 0.dp)
        require(groupVerticalPadding >= 0.dp)
    }

    companion object {
        /** Standard desktop menu geometry: 280 dp preferred width, 240–360 dp bounds and 560 dp maximum height. */
        val Desktop = ActionMenuBarStyle()

        /** Backwards-compatible alias for the standard desktop profile. */
        val Default = Desktop

        /** Compact IDE profile with the same bounded sizing policy and denser visual tokens. */
        val Compact = ActionMenuBarStyle(
            triggerHorizontalPadding = 5.5.dp,
            triggerVerticalPadding = 1.dp,
            triggerMinHeight = 48.dp,
            triggerCornerRadius = 6.dp,
            menuSpacing = 1.dp,
            triggerTextStyle = TextStyle(fontSize = 13.sp, lineHeight = 17.sp),
            popupWidth = 256.dp,
            popupMinWidth = 224.dp,
            popupMaxWidth = 320.dp,
            popupMaxHeight = 480.dp,
            popupWindowMargin = 12.dp,
            popupVerticalPadding = 3.dp,
            popupCornerRadius = 8.dp,
            popupElevation = 4.dp,
            itemMinHeight = 48.dp,
            itemHorizontalPadding = 12.dp,
            itemVerticalPadding = 2.dp,
            itemTextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
            secondaryTextStyle = TextStyle(fontSize = 11.sp, lineHeight = 14.sp),
            groupTextStyle = TextStyle(fontSize = 11.sp, lineHeight = 14.sp),
            iconSize = 16.dp,
            iconTextSpacing = 8.dp,
            groupHorizontalPadding = 12.dp,
            groupVerticalPadding = 4.dp,
        )

    }

    /**
     * Resolves a standard popup size against the current application window. The preferred
     * width is stable across menus; only a window smaller than the standard bounds shrinks it.
     * Height remains content-driven and is capped by the profile and the available window area.
     */
    fun resolveForWindow(windowWidth: Dp, windowHeight: Dp): ActionMenuBarStyle {
        require(windowWidth > 0.dp)
        require(windowHeight > 0.dp)

        val availableWidth = (windowWidth - popupWindowMargin * 2).coerceAtLeast(1.dp)
        val availableHeight = (windowHeight - popupWindowMargin * 2).coerceAtLeast(1.dp)
        val resolvedMaxWidth = popupMaxWidth.coerceAtMost(availableWidth)
        val resolvedMinWidth = popupMinWidth.coerceAtMost(resolvedMaxWidth)
        val preferredWidth = popupWidth ?: resolvedMaxWidth
        val resolvedWidth = preferredWidth.coerceIn(resolvedMinWidth, resolvedMaxWidth)
        val resolvedHeight = popupMaxHeight.coerceAtMost(availableHeight)

        return copy(
            popupWidth = resolvedWidth,
            popupMinWidth = resolvedMinWidth,
            popupMaxWidth = resolvedMaxWidth,
            popupMaxHeight = resolvedHeight,
        )
    }
}

/**
 * Sparse per-menu override. Null means inherit the corresponding host/profile token.
 *
 * TextStyle and Color remain Compose-layer values; Actions Core stays UI-framework independent.
 */
data class ActionMenuBarStyleOverride(
    val triggerHorizontalPadding: Dp? = null,
    val triggerVerticalPadding: Dp? = null,
    val triggerMinHeight: Dp? = null,
    val triggerCornerRadius: Dp? = null,
    val menuSpacing: Dp? = null,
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
    val popupDividerEnabled: Boolean? = null,
    val popupDividerVerticalSpacing: Dp? = null,
    val popupDividerHorizontalInset: Dp? = null,
    val menuBarDividerEnabled: Boolean? = null,
    val menuBarDividerColor: Color? = null,
    val menuBarDividerThickness: Dp? = null,
    val menuBarDividerHorizontalSpacing: Dp? = null,
    val menuBarDividerVerticalInset: Dp? = null,
    val groupContentColor: Color? = null,
    val popupWidth: Dp? = null,
    val popupMinWidth: Dp? = null,
    val popupMaxWidth: Dp? = null,
    val popupMaxHeight: Dp? = null,
    val popupWindowMargin: Dp? = null,
    val popupHorizontalPadding: Dp? = null,
    val popupVerticalPadding: Dp? = null,
    val popupCornerRadius: Dp? = null,
    val popupElevation: Dp? = null,
    val itemMinHeight: Dp? = null,
    val itemHorizontalPadding: Dp? = null,
    val itemVerticalPadding: Dp? = null,
    val itemTextStyle: TextStyle? = null,
    val secondaryTextStyle: TextStyle? = null,
    val groupTextStyle: TextStyle? = null,
    val dividerThickness: Dp? = null,
    val iconSize: Dp? = null,
    val iconTextSpacing: Dp? = null,
    val groupHorizontalPadding: Dp? = null,
    val groupVerticalPadding: Dp? = null,
) {
    fun applyTo(base: ActionMenuBarStyle): ActionMenuBarStyle = ActionMenuBarStyle(
        triggerHorizontalPadding = triggerHorizontalPadding ?: base.triggerHorizontalPadding,
        triggerVerticalPadding = triggerVerticalPadding ?: base.triggerVerticalPadding,
        triggerMinHeight = triggerMinHeight ?: base.triggerMinHeight,
        triggerCornerRadius = triggerCornerRadius ?: base.triggerCornerRadius,
        menuSpacing = menuSpacing ?: base.menuSpacing,
        triggerTextStyle = triggerTextStyle ?: base.triggerTextStyle,
        triggerSelectedContainer = triggerSelectedContainer ?: base.triggerSelectedContainer,
        triggerSelectedContent = triggerSelectedContent ?: base.triggerSelectedContent,
        triggerContainer = triggerContainer ?: base.triggerContainer,
        triggerContent = triggerContent ?: base.triggerContent,
        popupContainerColor = popupContainerColor ?: base.popupContainerColor,
        popupContentColor = popupContentColor ?: base.popupContentColor,
        itemContentColor = itemContentColor ?: base.itemContentColor,
        secondaryContentColor = secondaryContentColor ?: base.secondaryContentColor,
        dividerColor = dividerColor ?: base.dividerColor,
        popupDividerEnabled = popupDividerEnabled ?: base.popupDividerEnabled,
        popupDividerVerticalSpacing = popupDividerVerticalSpacing ?: base.popupDividerVerticalSpacing,
        popupDividerHorizontalInset = popupDividerHorizontalInset ?: base.popupDividerHorizontalInset,
        menuBarDividerEnabled = menuBarDividerEnabled ?: base.menuBarDividerEnabled,
        menuBarDividerColor = menuBarDividerColor ?: base.menuBarDividerColor,
        menuBarDividerThickness = menuBarDividerThickness ?: base.menuBarDividerThickness,
        menuBarDividerHorizontalSpacing = menuBarDividerHorizontalSpacing ?: base.menuBarDividerHorizontalSpacing,
        menuBarDividerVerticalInset = menuBarDividerVerticalInset ?: base.menuBarDividerVerticalInset,
        groupContentColor = groupContentColor ?: base.groupContentColor,
        popupWidth = popupWidth ?: base.popupWidth,
        popupMinWidth = popupMinWidth ?: base.popupMinWidth,
        popupMaxWidth = popupMaxWidth ?: base.popupMaxWidth,
        popupMaxHeight = popupMaxHeight ?: base.popupMaxHeight,
        popupWindowMargin = popupWindowMargin ?: base.popupWindowMargin,
        popupHorizontalPadding = popupHorizontalPadding ?: base.popupHorizontalPadding,
        popupVerticalPadding = popupVerticalPadding ?: base.popupVerticalPadding,
        popupCornerRadius = popupCornerRadius ?: base.popupCornerRadius,
        popupElevation = popupElevation ?: base.popupElevation,
        itemMinHeight = itemMinHeight ?: base.itemMinHeight,
        itemHorizontalPadding = itemHorizontalPadding ?: base.itemHorizontalPadding,
        itemVerticalPadding = itemVerticalPadding ?: base.itemVerticalPadding,
        itemTextStyle = itemTextStyle ?: base.itemTextStyle,
        secondaryTextStyle = secondaryTextStyle ?: base.secondaryTextStyle,
        groupTextStyle = groupTextStyle ?: base.groupTextStyle,
        dividerThickness = dividerThickness ?: base.dividerThickness,
        iconSize = iconSize ?: base.iconSize,
        iconTextSpacing = iconTextSpacing ?: base.iconTextSpacing,
        groupHorizontalPadding = groupHorizontalPadding ?: base.groupHorizontalPadding,
        groupVerticalPadding = groupVerticalPadding ?: base.groupVerticalPadding,
    )
}
