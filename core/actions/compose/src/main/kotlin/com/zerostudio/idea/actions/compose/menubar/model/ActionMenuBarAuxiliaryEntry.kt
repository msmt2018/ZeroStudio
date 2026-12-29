package com.zerostudio.idea.actions.compose.menubar.model

import androidx.compose.runtime.Composable
import com.zerostudio.idea.actions.core.model.ActionNodeId

/** Compose-only presentation content anchored to a position in an existing ActionTree menu. */
sealed interface ActionMenuBarAuxiliaryEntry {
    val parentPath: List<ActionNodeId>
    val order: Int

    data class Text(
        val nodeId: ActionNodeId,
        val text: String,
        override val parentPath: List<ActionNodeId> = emptyList(),
        override val order: Int = 0,
    ) : ActionMenuBarAuxiliaryEntry {
        init { require(text.isNotBlank()) }
    }

    data class Status(
        val nodeId: ActionNodeId,
        val text: String,
        val tone: Tone = Tone.NEUTRAL,
        override val parentPath: List<ActionNodeId> = emptyList(),
        override val order: Int = 0,
    ) : ActionMenuBarAuxiliaryEntry {
        init { require(text.isNotBlank()) }
        enum class Tone { NEUTRAL, INFO, SUCCESS, WARNING, ERROR }
    }

    data class TextField(
        val nodeId: ActionNodeId,
        val value: String,
        val onValueChange: (String) -> Unit,
        val label: String? = null,
        val placeholder: String? = null,
        val enabled: Boolean = true,
        val singleLine: Boolean = true,
        override val parentPath: List<ActionNodeId> = emptyList(),
        override val order: Int = 0,
    ) : ActionMenuBarAuxiliaryEntry {
        init {
            require(label == null || label.isNotBlank())
            require(placeholder == null || placeholder.isNotBlank())
        }
    }

    class Custom(
        val nodeId: ActionNodeId,
        val content: @Composable () -> Unit,
        override val parentPath: List<ActionNodeId> = emptyList(),
        override val order: Int = 0,
    ) : ActionMenuBarAuxiliaryEntry
}
