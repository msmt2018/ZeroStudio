package com.zerostudio.idea.actions.core.shortcut

/**
 * Hierarchical ownership boundary for a keyboard shortcut.
 *
 * A scope conflicts with itself, its ancestors and its descendants. Sibling scopes are isolated.
 * This models application → project → editor → component ownership without depending on Android
 * windows, Compose focus nodes or platform key-event classes.
 */
class ShortcutScope private constructor(
    val level: Level,
    val id: String,
    val parent: ShortcutScope?,
) {
    enum class Level { GLOBAL, APPLICATION, PROJECT, EDITOR, COMPONENT }

    init {
        require(id.isNotBlank()) { "Shortcut scope id cannot be blank" }
        when (level) {
            Level.GLOBAL -> require(parent == null && id == GLOBAL_ID) {
                "Global shortcut scope must be the unique root scope"
            }
            Level.APPLICATION -> require(parent == GLOBAL) {
                "Application shortcut scopes must be children of the global scope"
            }
            Level.PROJECT -> require(parent?.level == Level.APPLICATION) {
                "Project shortcut scopes must be children of an application scope"
            }
            Level.EDITOR -> require(parent?.level == Level.PROJECT) {
                "Editor shortcut scopes must be children of a project scope"
            }
            Level.COMPONENT -> require(parent != null && parent.level in setOf(Level.APPLICATION, Level.PROJECT, Level.EDITOR)) {
                "Component shortcut scopes must be children of an application, project or editor scope"
            }
        }
    }

    fun contains(other: ShortcutScope): Boolean {
        var current: ShortcutScope? = other
        while (current != null) {
            if (this == current) return true
            current = current.parent
        }
        return false
    }

    fun overlaps(other: ShortcutScope): Boolean = contains(other) || other.contains(this)

    override fun equals(other: Any?): Boolean =
        other is ShortcutScope && level == other.level && id == other.id && parent == other.parent

    override fun hashCode(): Int {
        var result = level.hashCode()
        result = 31 * result + id.hashCode()
        result = 31 * result + (parent?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        generateSequence(this) { it.parent }.toList().asReversed()
            .joinToString("/") { "${it.level.name.lowercase()}:${it.id}" }

    companion object {
        private const val GLOBAL_ID = "global"
        val GLOBAL = ShortcutScope(Level.GLOBAL, GLOBAL_ID, null)

        fun application(id: String): ShortcutScope =
            ShortcutScope(Level.APPLICATION, id, GLOBAL)

        fun project(application: ShortcutScope, id: String): ShortcutScope {
            require(application.level == Level.APPLICATION) { "Expected an application shortcut scope" }
            return ShortcutScope(Level.PROJECT, id, application)
        }

        fun editor(project: ShortcutScope, id: String): ShortcutScope {
            require(project.level == Level.PROJECT) { "Expected a project shortcut scope" }
            return ShortcutScope(Level.EDITOR, id, project)
        }

        fun component(parent: ShortcutScope, id: String): ShortcutScope {
            require(parent.level in setOf(Level.APPLICATION, Level.PROJECT, Level.EDITOR)) {
                "Component shortcut scope requires an application, project or editor parent"
            }
            return ShortcutScope(Level.COMPONENT, id, parent)
        }
    }
}
