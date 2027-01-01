package com.zerostudio.idea.editorcore.app

import android.content.Context
import com.zerostudio.idea.editor.api.ZeroEditorSettings
import com.zerostudio.idea.editor.api.ZeroEditorLineEnding
import com.zerostudio.idea.editor.api.ZeroEditorMultiCursorSettings

/**
 * Persists the Activity's editor-wide preferences.
 *
 * Document-specific EditorConfig values are intentionally not written here. A project config
 * resolver can later provide per-document overrides without mutating these global preferences.
 */
internal class EditorSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun load(): ZeroEditorSettings = ZeroEditorSettings(
        tabSize = preferences.getInt(KEY_TAB_SIZE, 4).coerceIn(1, 32),
        fastDeletion = preferences.getBoolean(KEY_FAST_DELETION, true),
        useIcuWordSelection = preferences.getBoolean(KEY_ICU_WORD_SELECTION, true),
        selectCompletionOnEnter = preferences.getBoolean(KEY_COMPLETION_ENTER, true),
        pinLineNumbers = preferences.getBoolean(KEY_PIN_LINE_NUMBERS, false),
        disableSoftKeyboardWithHardwareKeyboard = preferences.getBoolean(KEY_HARDWARE_KEYBOARD, true),
        showLineNumbers = preferences.getBoolean(KEY_LINE_NUMBERS, true),
        showMinimap = preferences.getBoolean(KEY_MINIMAP, false),
        stickyScroll = preferences.getBoolean(KEY_STICKY_SCROLL, false),
        wordWrap = preferences.getBoolean(KEY_WORD_WRAP, false),
        autoIndent = preferences.getBoolean(KEY_AUTO_INDENT, true),
        autoClosingBrackets = preferences.getBoolean(KEY_AUTO_CLOSE, true),
        renderWhitespace = preferences.getBoolean(KEY_WHITESPACE, false),
        textSizeSp = preferences.getFloat(KEY_TEXT_SIZE, 14f).coerceIn(6f, 100f),
        highlightCurrentLine = preferences.getBoolean(KEY_CURRENT_LINE, true),
        highlightBracketPairs = preferences.getBoolean(KEY_BRACKET_PAIRS, true),
        highlightCurrentBlock = preferences.getBoolean(KEY_CURRENT_BLOCK, false),
        stickyTextSelection = preferences.getBoolean(KEY_STICKY_SELECTION, false),
        cursorAnimation = preferences.getBoolean(KEY_CURSOR_ANIMATION, true),
        inputBehavior = runCatching {
            com.zerostudio.idea.editor.api.ZeroEditorInputBehavior.valueOf(
                preferences.getString(KEY_INPUT_BEHAVIOR, com.zerostudio.idea.editor.api.ZeroEditorInputBehavior.SUGGESTIONS.name)
                    ?: com.zerostudio.idea.editor.api.ZeroEditorInputBehavior.SUGGESTIONS.name,
            )
        }.getOrDefault(com.zerostudio.idea.editor.api.ZeroEditorInputBehavior.SUGGESTIONS),
        lineEnding = runCatching {
            ZeroEditorLineEnding.valueOf(preferences.getString(KEY_LINE_ENDING, ZeroEditorLineEnding.LF.name) ?: ZeroEditorLineEnding.LF.name)
        }.getOrDefault(ZeroEditorLineEnding.LF),
        insertFinalNewline = preferences.getBoolean(KEY_FINAL_NEWLINE, false),
        trimTrailingWhitespace = preferences.getBoolean(KEY_TRIM_TRAILING, false),
        multiCursor = ZeroEditorMultiCursorSettings(
            enabled = preferences.getBoolean(KEY_MULTI_CURSOR_ENABLED, false),
            maximumCursorCount = preferences.getInt(KEY_MULTI_CURSOR_LIMIT, 32).coerceIn(
                ZeroEditorMultiCursorSettings.MINIMUM_CURSOR_COUNT,
                ZeroEditorMultiCursorSettings.MAXIMUM_CURSOR_COUNT,
            ),
        ),
    )

    fun save(settings: ZeroEditorSettings) {
        preferences.edit()
            .putInt(KEY_TAB_SIZE, settings.tabSize)
            .putBoolean(KEY_FAST_DELETION, settings.fastDeletion)
            .putBoolean(KEY_ICU_WORD_SELECTION, settings.useIcuWordSelection)
            .putBoolean(KEY_COMPLETION_ENTER, settings.selectCompletionOnEnter)
            .putBoolean(KEY_PIN_LINE_NUMBERS, settings.pinLineNumbers)
            .putBoolean(KEY_HARDWARE_KEYBOARD, settings.disableSoftKeyboardWithHardwareKeyboard)
            .putBoolean(KEY_LINE_NUMBERS, settings.showLineNumbers)
            .putBoolean(KEY_MINIMAP, settings.showMinimap)
            .putBoolean(KEY_STICKY_SCROLL, settings.stickyScroll)
            .putBoolean(KEY_WORD_WRAP, settings.wordWrap)
            .putBoolean(KEY_AUTO_INDENT, settings.autoIndent)
            .putBoolean(KEY_AUTO_CLOSE, settings.autoClosingBrackets)
            .putBoolean(KEY_WHITESPACE, settings.renderWhitespace)
            .putFloat(KEY_TEXT_SIZE, settings.textSizeSp)
            .putBoolean(KEY_CURRENT_LINE, settings.highlightCurrentLine ?: true)
            .putBoolean(KEY_BRACKET_PAIRS, settings.highlightBracketPairs ?: true)
            .putBoolean(KEY_CURRENT_BLOCK, settings.highlightCurrentBlock ?: false)
            .putBoolean(KEY_STICKY_SELECTION, settings.stickyTextSelection ?: false)
            .putBoolean(KEY_CURSOR_ANIMATION, settings.cursorAnimation)
            .putString(KEY_INPUT_BEHAVIOR, settings.inputBehavior.name)
            .putString(KEY_LINE_ENDING, settings.lineEnding.name)
            .putBoolean(KEY_FINAL_NEWLINE, settings.insertFinalNewline)
            .putBoolean(KEY_TRIM_TRAILING, settings.trimTrailingWhitespace)
            .putBoolean(KEY_MULTI_CURSOR_ENABLED, settings.multiCursor.enabled)
            .putInt(KEY_MULTI_CURSOR_LIMIT, settings.multiCursor.maximumCursorCount)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "zero_editor_preferences"
        const val KEY_TAB_SIZE = "tab_size"
        const val KEY_FAST_DELETION = "fast_deletion"
        const val KEY_ICU_WORD_SELECTION = "icu_word_selection"
        const val KEY_COMPLETION_ENTER = "completion_enter"
        const val KEY_PIN_LINE_NUMBERS = "pin_line_numbers"
        const val KEY_HARDWARE_KEYBOARD = "hardware_keyboard"
        const val KEY_LINE_NUMBERS = "line_numbers"
        const val KEY_MINIMAP = "minimap"
        const val KEY_STICKY_SCROLL = "sticky_scroll"
        const val KEY_WORD_WRAP = "word_wrap"
        const val KEY_AUTO_INDENT = "auto_indent"
        const val KEY_AUTO_CLOSE = "auto_close"
        const val KEY_WHITESPACE = "whitespace"
        const val KEY_TEXT_SIZE = "text_size"
        const val KEY_CURRENT_LINE = "current_line"
        const val KEY_BRACKET_PAIRS = "bracket_pairs"
        const val KEY_CURRENT_BLOCK = "current_block"
        const val KEY_STICKY_SELECTION = "sticky_selection"
        const val KEY_INPUT_BEHAVIOR = "input_behavior"
        const val KEY_CURSOR_ANIMATION = "cursor_animation"
        const val KEY_LINE_ENDING = "line_ending"
        const val KEY_FINAL_NEWLINE = "final_newline"
        const val KEY_TRIM_TRAILING = "trim_trailing_whitespace"
        const val KEY_MULTI_CURSOR_ENABLED = "multi_cursor_enabled"
        const val KEY_MULTI_CURSOR_LIMIT = "multi_cursor_limit"
    }
}
