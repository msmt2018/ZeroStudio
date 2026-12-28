package com.zerostudio.idea.actions.compose.menubar.interaction

import androidx.compose.runtime.Immutable
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId

/**
 * Immutable navigation state for a desktop-style menu hierarchy.
 *
 * [entryPath] contains submenu entry IDs from the active top-level menu down to the
 * currently displayed level. The menu renderer owns this state; action execution does not.
 */
@Immutable
data class MenuBarInteractionState(
    val activeMenuId: ActionMenuBarMenuId? = null,
    val entryPath: List<String> = emptyList(),
    val focusedEntryId: String? = null,
    val keyboardMode: Boolean = false,
) {
    val isOpen: Boolean
        get() = activeMenuId != null

    val depth: Int
        get() = entryPath.size

    fun openMenu(id: ActionMenuBarMenuId, keyboard: Boolean = false): MenuBarInteractionState =
        if (activeMenuId == id) {
            closed()
        } else {
            MenuBarInteractionState(
                activeMenuId = id,
                keyboardMode = keyboard,
            )
        }

    fun toggleMenu(id: ActionMenuBarMenuId, keyboard: Boolean = false): MenuBarInteractionState =
        openMenu(id, keyboard)

    fun openSubmenu(
        entryId: String,
        keyboard: Boolean = keyboardMode,
    ): MenuBarInteractionState {
        require(entryId.isNotBlank()) { "Submenu entry ID cannot be blank" }
        if (!isOpen) return this
        return copy(
            entryPath = entryPath + entryId,
            focusedEntryId = null,
            keyboardMode = keyboard,
        )
    }

    fun focus(entryId: String?, keyboard: Boolean = true): MenuBarInteractionState {
        require(entryId == null || entryId.isNotBlank()) {
            "Focused entry ID cannot be blank"
        }
        return copy(focusedEntryId = entryId, keyboardMode = keyboard)
    }

    /** Escape closes one submenu level; at the root it closes the entire menu. */
    fun back(): MenuBarInteractionState {
        if (!isOpen) return this
        if (entryPath.isEmpty()) return closed()
        return copy(
            entryPath = entryPath.dropLast(1),
            focusedEntryId = null,
        )
    }

    fun closeSubmenus(): MenuBarInteractionState =
        if (!isOpen) this else copy(entryPath = emptyList(), focusedEntryId = null)

    fun dismiss(): MenuBarInteractionState = closed()

    /**
     * Reconciles state after a menu contribution or submenu entry is removed.
     * A missing active menu closes the popup; a missing path suffix is truncated.
     */
    fun reconcile(
        availableMenuIds: Set<ActionMenuBarMenuId>,
        validEntryPaths: Set<List<String>>? = null,
    ): MenuBarInteractionState {
        val active = activeMenuId ?: return this
        if (active !in availableMenuIds) return closed()
        if (validEntryPaths == null || entryPath.isEmpty()) return this

        var retained = entryPath
        while (retained.isNotEmpty() && retained !in validEntryPaths) {
            retained = retained.dropLast(1)
        }
        return if (retained == entryPath) this else copy(
            entryPath = retained,
            focusedEntryId = null,
        )
    }

    private fun closed() = MenuBarInteractionState()

    companion object {
        val Closed = MenuBarInteractionState()
    }
}
