package com.zerostudio.idea.shortcuts.core

/** Default text/soft-keyboard mapping for printable ASCII shortcut keys. */
object StandardVirtualKeyboardMapper : VirtualKeyboardMapper {
    override fun mapTextShortcut(character: Char, modifiers: Set<ShortcutModifier>): ShortcutStroke? {
        val key = when (character.lowercaseChar()) {
            in 'a'..'z' -> ShortcutKey.valueOf(character.lowercaseChar().uppercaseChar().toString())
            in '0'..'9' -> ShortcutKey.valueOf("DIGIT_$character")
            ' ' -> ShortcutKey.SPACE
            '\n', '\r' -> ShortcutKey.ENTER
            '\t' -> ShortcutKey.TAB
            '\b' -> ShortcutKey.BACKSPACE
            '+' -> ShortcutKey.PLUS
            '*' -> ShortcutKey.ASTERISK
            '-' -> ShortcutKey.MINUS
            '=' -> ShortcutKey.EQUALS
            ',' -> ShortcutKey.COMMA
            '.' -> ShortcutKey.PERIOD
            '/' -> ShortcutKey.SLASH
            '\\' -> ShortcutKey.BACKSLASH
            ';' -> ShortcutKey.SEMICOLON
            '\'' -> ShortcutKey.APOSTROPHE
            '[' -> ShortcutKey.LEFT_BRACKET
            ']' -> ShortcutKey.RIGHT_BRACKET
            '`' -> ShortcutKey.GRAVE
            else -> return null
        }
        return ShortcutStroke(key, modifiers)
    }
}
