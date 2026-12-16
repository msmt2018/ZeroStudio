package com.zerostudio.idea.shortcuts.core

import java.util.Collections

@JvmInline
value class ShortcutCommandId(val value: String) {
    init { require(value.isNotBlank()) { "Shortcut command id cannot be blank" } }
    override fun toString(): String = value
}

enum class ShortcutModifier { CTRL, ALT, SHIFT, META, ALT_GRAPH }

enum class ShortcutKey {
    A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, Z,
    DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4, DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12, F13, F14, F15, F16, F17, F18, F19, F20, F21, F22, F23, F24,
    ENTER, ESCAPE, SPACE, TAB, BACKSPACE, DELETE, INSERT, CAPS_LOCK, NUM_LOCK, SCROLL_LOCK, PRINT_SCREEN, PAUSE,\n    CONTEXT_MENU, MENU, HELP, CLEAR,
    HOME, END, PAGE_UP, PAGE_DOWN, ARROW_UP, ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT,
    PLUS, MINUS, ASTERISK, EQUALS, COMMA, PERIOD, SLASH, BACKSLASH, SEMICOLON, APOSTROPHE,
    LEFT_BRACKET, RIGHT_BRACKET, GRAVE,
}

enum class ShortcutKeyLocation { STANDARD, LEFT, RIGHT, NUMPAD, UNKNOWN }
enum class ShortcutInputSource { HARDWARE, VIRTUAL, ACCESSIBILITY, PROGRAMMATIC }

data class ShortcutInputEvent(
    val stroke: ShortcutStroke,
    val source: ShortcutInputSource,
    val physicalCode: PhysicalKeyCode? = null,
    val deviceId: String? = null,
)

class ShortcutStroke(
    val key: ShortcutKey,
    modifiers: Collection<ShortcutModifier> = emptySet(),
    val location: ShortcutKeyLocation = ShortcutKeyLocation.STANDARD,
) {
    val modifiers: Set<ShortcutModifier> =
        Collections.unmodifiableSet(modifiers.toSortedSet(compareBy { it.ordinal }))
    init {
        require(this.modifiers.size == modifiers.size) { "A shortcut stroke cannot repeat a modifier" }
        require(!(ShortcutModifier.ALT_GRAPH in this.modifiers && ShortcutModifier.CTRL in this.modifiers)) {
            "AltGraph must not be combined with Ctrl in one stroke"
        }
    }
    override fun equals(other: Any?): Boolean =
        other is ShortcutStroke && key == other.key && modifiers == other.modifiers && location == other.location
    override fun hashCode(): Int = 31 * (31 * key.hashCode() + modifiers.hashCode()) + location.hashCode()
    override fun toString(): String =
        (modifiers.map { it.name } + key.name).joinToString("+")
}

class ShortcutScope private constructor(
    val level: Level,
    val id: String,
    val parent: ShortcutScope?,
) {
    enum class Level { GLOBAL, APPLICATION, PROJECT, EDITOR, DIALOG, COMPONENT }

    init {
        require(id.isNotBlank())
        when (level) {
            Level.GLOBAL -> require(parent == null && id == GLOBAL_ID)
            Level.APPLICATION -> require(parent == GLOBAL)
            Level.PROJECT -> require(parent?.level == Level.APPLICATION)
            Level.EDITOR -> require(parent?.level == Level.PROJECT)
            Level.DIALOG -> require(parent != null && parent.level in setOf(Level.PROJECT, Level.APPLICATION, Level.EDITOR))
            Level.COMPONENT -> require(parent != null && parent.level != Level.GLOBAL)
        }
    }

    fun contains(other: ShortcutScope): Boolean =
        generateSequence(other) { it.parent }.any { it == this }

    fun overlaps(other: ShortcutScope): Boolean = contains(other) || other.contains(this)

    override fun equals(other: Any?): Boolean =
        other is ShortcutScope && level == other.level && id == other.id && parent == other.parent
    override fun hashCode(): Int = 31 * (31 * level.hashCode() + id.hashCode()) + (parent?.hashCode() ?: 0)
    override fun toString(): String = generateSequence(this) { it.parent }.toList().asReversed()
        .joinToString("/") { "${it.level.name.lowercase()}:${it.id}" }

    companion object {
        private const val GLOBAL_ID = "global"
        val GLOBAL = ShortcutScope(Level.GLOBAL, GLOBAL_ID, null)
        fun application(id: String) = ShortcutScope(Level.APPLICATION, id, GLOBAL)
        fun project(application: ShortcutScope, id: String): ShortcutScope {
            require(application.level == Level.APPLICATION)
            return ShortcutScope(Level.PROJECT, id, application)
        }
        fun editor(project: ShortcutScope, id: String): ShortcutScope {
            require(project.level == Level.PROJECT)
            return ShortcutScope(Level.EDITOR, id, project)
        }
        fun dialog(parent: ShortcutScope, id: String): ShortcutScope {
            require(parent.level in setOf(Level.APPLICATION, Level.PROJECT, Level.EDITOR))
            return ShortcutScope(Level.DIALOG, id, parent)
        }
        fun component(parent: ShortcutScope, id: String): ShortcutScope {
            require(parent.level != Level.GLOBAL)
            return ShortcutScope(Level.COMPONENT, id, parent)
        }
    }
}

class Shortcut(strokes: Collection<ShortcutStroke>, val scope: ShortcutScope, val priority: Int = 0) {
    val strokes: List<ShortcutStroke> = Collections.unmodifiableList(strokes.toList())
    init { require(this.strokes.size in 1..4) { "A shortcut sequence must contain 1..4 strokes" } }
    fun conflictsWith(other: Shortcut): Boolean = strokes == other.strokes && scope.overlaps(other.scope)
    fun isPrefixOf(other: Shortcut): Boolean =
        strokes.size < other.strokes.size && other.strokes.take(strokes.size) == strokes && scope.overlaps(other.scope)
    override fun equals(other: Any?): Boolean =
        other is Shortcut && strokes == other.strokes && scope == other.scope && priority == other.priority
    override fun hashCode(): Int = 31 * (31 * strokes.hashCode() + scope.hashCode()) + priority
    override fun toString(): String = strokes.joinToString(" ") { stroke ->
        (stroke.modifiers.sortedBy { it.ordinal }.map { it.name } + stroke.key.name).joinToString("+")
    }
}

data class ShortcutConflict(
    val requestedCommandId: ShortcutCommandId,
    val registeredCommandId: ShortcutCommandId,
    val requestedShortcut: Shortcut,
    val registeredShortcut: Shortcut,
)

data class PhysicalKeyCode(val page: Int, val usage: Int) {
    init { require(page in 0..0xFFFF && usage in 0..0xFFFF) }
    val packed: Int get() = (page shl 16) or usage
}

interface PhysicalKeyboardLayout {
    val id: String
    fun resolve(code: PhysicalKeyCode): ShortcutKey?
    fun resolveModifier(code: PhysicalKeyCode): ShortcutModifier? = null
}

interface VirtualKeyboardMapper {
    fun mapKey(key: ShortcutKey, modifiers: Set<ShortcutModifier> = emptySet()): ShortcutStroke =
        ShortcutStroke(key, modifiers)
    fun mapTextShortcut(character: Char, modifiers: Set<ShortcutModifier> = emptySet()): ShortcutStroke?
    fun mapTextInput(character: Char, modifiers: Set<ShortcutModifier> = emptySet()): ShortcutInputEvent? =
        mapTextShortcut(character, modifiers)?.let { ShortcutInputEvent(it, ShortcutInputSource.VIRTUAL) }
}
