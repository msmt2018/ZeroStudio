package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionId

/**
 * A rejected binding whose key sequence overlaps an already registered binding in the active
 * scope hierarchy. Conflicts are reported rather than silently shadowed or resolved by order.
 */
data class ShortcutConflict(
    val requestedActionId: ActionId,
    val registeredActionId: ActionId,
    val requestedShortcut: Shortcut,
    val registeredShortcut: Shortcut,
)
