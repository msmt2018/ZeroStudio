package com.zerostudio.idea.actions.compose.interaction

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionHapticFeedbackTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun disabledPolicyDoesNotEmitFeedback() {
        val recorder = RecordingHapticFeedback()
        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                val feedback = rememberActionHapticFeedback(ActionHapticPolicy.Disabled)
                SideEffect {
                    feedback.perform(ActionHapticEvent.CONFIRMED_ACTION)
                    feedback.perform(ActionHapticEvent.TOGGLE_ON)
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue(recorder.events.isEmpty())
    }

    @Test
    fun semanticEventsMapToPlatformFeedbackTypes() {
        val recorder = RecordingHapticFeedback()
        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                val feedback = rememberActionHapticFeedback()
                SideEffect {
                    feedback.perform(ActionHapticEvent.CONFIRMED_ACTION)
                    feedback.perform(ActionHapticEvent.REJECTED_ACTION)
                    feedback.perform(ActionHapticEvent.TOGGLE_ON)
                    feedback.perform(ActionHapticEvent.TOGGLE_OFF)
                    feedback.perform(ActionHapticEvent.CONTEXT_MENU)
                    feedback.perform(ActionHapticEvent.GESTURE_THRESHOLD)
                    feedback.perform(ActionHapticEvent.GESTURE_END)
                    feedback.perform(ActionHapticEvent.SELECTION_TICK)
                    feedback.perform(ActionHapticEvent.FREQUENT_SELECTION_TICK)
                    feedback.perform(ActionHapticEvent.FREQUENT_SELECTION_TICK)
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                HapticFeedbackType.Confirm,
                HapticFeedbackType.Reject,
                HapticFeedbackType.ToggleOn,
                HapticFeedbackType.ToggleOff,
                HapticFeedbackType.ContextClick,
                HapticFeedbackType.GestureThresholdActivate,
                HapticFeedbackType.GestureEnd,
                HapticFeedbackType.SegmentTick,
                HapticFeedbackType.SegmentFrequentTick,
            ),
            recorder.events,
        )
    }

    @Test
    fun ordinaryKeyboardActivationIsOptIn() {
        val recorder = RecordingHapticFeedback()
        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                val feedback = rememberActionHapticFeedback()
                SideEffect { feedback.perform(ActionHapticEvent.KEYBOARD_ACTIVATION) }
            }
        }
        composeRule.waitForIdle()
        assertTrue(recorder.events.isEmpty())
    }

    private class RecordingHapticFeedback : HapticFeedback {
        val events = mutableListOf<HapticFeedbackType>()

        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events += hapticFeedbackType
        }
    }
}
