package com.zerostudio.idea.editorcore.app

import com.zerostudio.idea.editor.api.ZeroEditorInputBehavior
import com.zerostudio.idea.editor.api.ZeroEditorLineEnding
import com.zerostudio.idea.editor.api.ZeroEditorMultiCursorSettings
import com.zerostudio.idea.editor.api.ZeroEditorSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EditorSettingsStoreTest {
    @Test
    fun persistsEditorInteractionAndSavePreferences() {
        val application = RuntimeEnvironment.getApplication<android.app.Application>()
        val store = EditorSettingsStore(application)
        val settings = ZeroEditorSettings(
            tabSize = 2,
            fastDeletion = false,
            useIcuWordSelection = false,
            selectCompletionOnEnter = false,
            pinLineNumbers = true,
            showLineNumbers = false,
            showMinimap = true,
            stickyScroll = true,
            wordWrap = true,
            autoIndent = false,
            autoClosingBrackets = false,
            renderWhitespace = true,
            textSizeSp = 17f,
            highlightCurrentLine = false,
            highlightBracketPairs = false,
            highlightCurrentBlock = true,
            stickyTextSelection = true,
            cursorAnimation = false,
            inputBehavior = ZeroEditorInputBehavior.NO_SUGGESTIONS,
            lineEnding = ZeroEditorLineEnding.CRLF,
            insertFinalNewline = true,
            trimTrailingWhitespace = true,
            multiCursor = ZeroEditorMultiCursorSettings(enabled = true, maximumCursorCount = 64),
        )

        store.save(settings)
        val restored = store.load()

        assertEquals(settings.tabSize, restored.tabSize)
        assertEquals(settings.fastDeletion, restored.fastDeletion)
        assertEquals(settings.useIcuWordSelection, restored.useIcuWordSelection)
        assertEquals(settings.selectCompletionOnEnter, restored.selectCompletionOnEnter)
        assertEquals(settings.pinLineNumbers, restored.pinLineNumbers)
        assertEquals(settings.showLineNumbers, restored.showLineNumbers)
        assertEquals(settings.showMinimap, restored.showMinimap)
        assertEquals(settings.stickyScroll, restored.stickyScroll)
        assertEquals(settings.wordWrap, restored.wordWrap)
        assertEquals(settings.autoIndent, restored.autoIndent)
        assertEquals(settings.autoClosingBrackets, restored.autoClosingBrackets)
        assertEquals(settings.renderWhitespace, restored.renderWhitespace)
        assertEquals(settings.textSizeSp, restored.textSizeSp, 0.001f)
        assertEquals(settings.highlightCurrentLine, restored.highlightCurrentLine)
        assertEquals(settings.highlightBracketPairs, restored.highlightBracketPairs)
        assertEquals(settings.highlightCurrentBlock, restored.highlightCurrentBlock)
        assertEquals(settings.stickyTextSelection, restored.stickyTextSelection)
        assertEquals(settings.cursorAnimation, restored.cursorAnimation)
        assertEquals(settings.inputBehavior, restored.inputBehavior)
        assertEquals(settings.lineEnding, restored.lineEnding)
        assertTrue(restored.insertFinalNewline)
        assertTrue(restored.trimTrailingWhitespace)
        assertEquals(settings.multiCursor, restored.multiCursor)
    }
}
