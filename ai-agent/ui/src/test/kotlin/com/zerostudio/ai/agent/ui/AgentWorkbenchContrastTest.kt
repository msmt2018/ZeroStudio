package com.zerostudio.ai.agent.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWorkbenchContrastTest {

    @Test
    fun secondaryTextMeetsWcagAaOnBothCanvases() {
        assertAtLeastAa(AgentWorkbenchPalette.darkInkSecondary, AgentWorkbenchPalette.darkCanvas)
        assertAtLeastAa(AgentWorkbenchPalette.lightInkSecondary, AgentWorkbenchPalette.lightCanvas)
    }

    @Test
    fun primaryButtonForegroundMeetsWcagAaOnAmber() {
        assertAtLeastAa(AgentWorkbenchPalette.darkOnAmber, AgentWorkbenchPalette.darkAmber)
        assertAtLeastAa(AgentWorkbenchPalette.lightOnAmber, AgentWorkbenchPalette.lightAmber)
    }

    @Test
    fun semanticStatusColorsMeetWcagAaOnCanvas() {
        assertAtLeastAa(AgentWorkbenchPalette.darkSuccess, AgentWorkbenchPalette.darkCanvas)
        assertAtLeastAa(AgentWorkbenchPalette.lightSuccess, AgentWorkbenchPalette.lightCanvas)
        assertAtLeastAa(AgentWorkbenchPalette.darkError, AgentWorkbenchPalette.darkCanvas)
        assertAtLeastAa(AgentWorkbenchPalette.lightError, AgentWorkbenchPalette.lightCanvas)
    }

    private fun assertAtLeastAa(
        foreground: androidx.compose.ui.graphics.Color,
        background: androidx.compose.ui.graphics.Color,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("Expected WCAG AA contrast >= 4.5, actual=$ratio", ratio >= 4.5)
    }

    private fun contrastRatio(
        first: androidx.compose.ui.graphics.Color,
        second: androidx.compose.ui.graphics.Color,
    ): Double {
        val lighter = maxOf(relativeLuminance(first), relativeLuminance(second))
        val darker = minOf(relativeLuminance(first), relativeLuminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: androidx.compose.ui.graphics.Color): Double {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92
            else Math.pow((value + 0.055) / 1.055, 2.4)
        }

        return 0.2126 * linear(color.red) +
            0.7152 * linear(color.green) +
            0.0722 * linear(color.blue)
    }
}
