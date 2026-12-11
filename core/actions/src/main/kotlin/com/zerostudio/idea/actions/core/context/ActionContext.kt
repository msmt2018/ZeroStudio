package com.zerostudio.idea.actions.core.context

import com.zerostudio.idea.actions.core.identity.ActionContextId
import java.net.URI
import java.util.Collections

/** Origin surface used for policy and analytics; it is not a UI object reference. */
enum class ActionSurface {
    TOOLBAR, OVERFLOW_MENU, CONTEXT_MENU, COMMAND_PALETTE,
    SHORTCUT, NAVIGATION, AUTOMATION, PROGRAMMATIC
}

/** Monotonic revisions allow handlers and resolvers to detect stale editor/project state. */
data class ActionRevision(
    val project: Long = 0,
    val document: Long = 0,
    val selection: Long = 0,
    val presentation: Long = 0
) {
    init {
        require(project >= 0 && document >= 0 && selection >= 0 && presentation >= 0) {
            "Action revisions must be non-negative"
        }
    }
}

/** Serializable-value boundary; platform objects and arbitrary Any values are excluded. */
sealed interface ActionValue {
    data class Text(val value: String) : ActionValue
    data class Flag(val value: Boolean) : ActionValue
    data class Integer(val value: Long) : ActionValue
    data class Decimal(val value: Double) : ActionValue {
        init { require(value.isFinite()) { "Action decimal values must be finite" } }
    }
    data class UriValue(val value: URI) : ActionValue
    class TextList(values: List<String>) : ActionValue {
        val values: List<String> = Collections.unmodifiableList(ArrayList(values))
        override fun equals(other: Any?): Boolean = other is TextList && values == other.values
        override fun hashCode(): Int = values.hashCode()
        override fun toString(): String = "TextList(values=$values)"
    }
}

/**
 * Immutable, UI-free snapshot of the environment in which an action is evaluated or invoked.
 * Editor, Activity, Fragment, View, Context and Compose state references must never be retained.
 */
class ActionContextSnapshot(
    val applicationId: String,
    val contextId: ActionContextId,
    val projectId: String? = null,
    val editorSessionId: String? = null,
    val windowId: String? = null,
    val currentFile: URI? = null,
    val languageId: String? = null,
    val surface: ActionSurface = ActionSurface.PROGRAMMATIC,
    val revision: ActionRevision = ActionRevision(),
    attributes: Map<String, ActionValue> = emptyMap()
) {
    val attributes: Map<String, ActionValue> =
        Collections.unmodifiableMap(LinkedHashMap(attributes))

    init {
        require(applicationId.isNotBlank()) { "applicationId must not be blank" }
        require(projectId == null || projectId.isNotBlank()) { "projectId must not be blank" }
        require(editorSessionId == null || editorSessionId.isNotBlank()) {
            "editorSessionId must not be blank"
        }
        require(windowId == null || windowId.isNotBlank()) { "windowId must not be blank" }
        require(languageId == null || languageId.isNotBlank()) { "languageId must not be blank" }
        require(this.attributes.keys.all { it.isNotBlank() }) {
            "Action context attribute keys must not be blank"
        }
    }

    operator fun get(key: String): ActionValue? = attributes[key]

    override fun equals(other: Any?): Boolean =
        other is ActionContextSnapshot &&
            applicationId == other.applicationId &&
            contextId == other.contextId &&
            projectId == other.projectId &&
            editorSessionId == other.editorSessionId &&
            windowId == other.windowId &&
            currentFile == other.currentFile &&
            languageId == other.languageId &&
            surface == other.surface &&
            revision == other.revision &&
            attributes == other.attributes

    override fun hashCode(): Int {
        var result = applicationId.hashCode()
        result = 31 * result + contextId.hashCode()
        result = 31 * result + (projectId?.hashCode() ?: 0)
        result = 31 * result + (editorSessionId?.hashCode() ?: 0)
        result = 31 * result + (windowId?.hashCode() ?: 0)
        result = 31 * result + (currentFile?.hashCode() ?: 0)
        result = 31 * result + (languageId?.hashCode() ?: 0)
        result = 31 * result + surface.hashCode()
        result = 31 * result + revision.hashCode()
        result = 31 * result + attributes.hashCode()
        return result
    }
}
