package com.zerostudio.idea.actions.core.shortcut

import java.util.Collections

/** Modifier keys are semantic; renderers map them to the host platform's labels and key codes. */
enum class ShortcutModifier { CTRL, ALT, SHIFT, META, ALT_GRAPH }

/**
 * Platform-neutral logical key vocabulary.
 *
 * The model intentionally avoids Android KeyEvent, AWT KeyEvent and Compose Key so definitions
 * can be persisted, indexed and consumed by Android, desktop and test hosts.
 */
enum class ShortcutKey {
    A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P, Q, R, S, T, U, V, W, X, Y, Z,
    DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4, DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12, F13, F14, F15, F16, F17, F18, F19, F20, F21, F22, F23, F24,
    ENTER, ESCAPE, SPACE, TAB, BACKSPACE, DELETE, INSERT,
    HOME, END, PAGE_UP, PAGE_DOWN, ARROW_UP, ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT,
    PLUS, MINUS, EQUALS, COMMA, PERIOD, SLASH, BACKSLASH, SEMICOLON, APOSTROPHE,
    LEFT_BRACKET, RIGHT_BRACKET, GRAVE,
}

/** One physical/logical key stroke with a normalized immutable modifier set. */
class ShortcutStroke(
    val key: ShortcutKey,
    modifiers: Collection<ShortcutModifier> = emptySet(),
) {
    val modifiers: Set<ShortcutModifier> =
        Collections.unmodifiableSet(modifiers.toSortedSet(compareBy(ShortcutModifier::ordinal)))

    init {
        require(this.modifiers.size == modifiers.size) { "A shortcut stroke cannot repeat a modifier" }
    }

    override fun equals(other: Any?): Boolean =
        other is ShortcutStroke && key == other.key && modifiers == other.modifiers

    override fun hashCode(): Int = 31 * key.hashCode() + modifiers.hashCode()

    override fun toString(): String =
        modifiers.joinToString("+") + if (modifiers.isEmpty()) key.name else "+${key.name}"
}

/**
 * Immutable shortcut sequence. Multiple instances on an ActionDefinition represent alternatives;
 * larger priority values are preferred for compact presentation and dispatch registration.
 *
 * A sequence contains one to four strokes. Scope overlap determines whether two equal sequences
 * compete for the same key binding.
 */
class Shortcut(
    strokes: Collection<ShortcutStroke>,
    val scope: ShortcutScope = ShortcutScope.GLOBAL,
    val priority: Int = 0,
) {
    val strokes: List<ShortcutStroke> = Collections.unmodifiableList(strokes.toList())

    init {
        require(this.strokes.size in 1..4) { "A shortcut sequence must contain between 1 and 4 strokes" }
        require(this.strokes.none { it.modifiers.contains(ShortcutModifier.ALT_GRAPH) &&
            it.modifiers.contains(ShortcutModifier.CTRL) }) {
            "AltGraph must not be combined with Ctrl in the same shortcut stroke"
        }
    }

    fun conflictsWith(other: Shortcut): Boolean =
        strokes == other.strokes && scope.overlaps(other.scope)

    override fun equals(other: Any?): Boolean =
        other is Shortcut && strokes == other.strokes && scope == other.scope && priority == other.priority

    override fun hashCode(): Int {
        var result = strokes.hashCode()
        result = 31 * result + scope.hashCode()
        result = 31 * result + priority
        return result
    }

    override fun toString(): String = strokes.joinToString(" ") { it.toString() }
}
