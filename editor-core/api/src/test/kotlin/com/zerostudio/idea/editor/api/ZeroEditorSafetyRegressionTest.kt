package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet
import io.github.rosemoe.sora.widget.CodeEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ZeroEditorSafetyRegressionTest {

    @Test
    fun invalidSnippetDoesNotDeleteCurrentSelection() {
        val editor = CodeEditor(RuntimeEnvironment.getApplication())
        try {
            editor.setText("selected text")
            editor.setSelectionRegion(0, 0, 0, "selected text".length)

            val controller = ZeroEditorSnippetController(editor)
            val inserted = controller.insert(CodeSnippet.Builder().build())

            assertFalse(inserted)
            assertEquals("selected text", editor.text.toString())
            assertEquals("selected text", editor.text.substring(
                editor.cursor.left.index,
                editor.cursor.right.index,
            ))
        } finally {
            editor.release()
        }
    }

    @Test
    fun diagnosticsFromPreviousDocumentVersionAreRejected() {
        val editor = CodeEditor(RuntimeEnvironment.getApplication())
        val controller = ZeroEditorDiagnosticsController(editor)
        try {
            editor.setText("abc")
            val analysisVersion = controller.currentDocumentVersion

            editor.text.insert(0, 0, "x")

            val diagnostic = ZeroEditorDiagnostic(
                id = 1L,
                startIndex = 0,
                endIndex = 1,
                severity = ZeroEditorDiagnosticSeverity.ERROR,
                briefMessage = "stale",
            )

            assertFalse(controller.setDiagnostics(analysisVersion, listOf(diagnostic)))
            assertTrue(controller.diagnostics().isEmpty())

            val currentVersion = controller.currentDocumentVersion
            assertTrue(controller.setDiagnostics(currentVersion, listOf(diagnostic)))
            assertEquals(1, controller.diagnostics().size)
        } finally {
            controller.close()
            editor.release()
        }
    }
}
