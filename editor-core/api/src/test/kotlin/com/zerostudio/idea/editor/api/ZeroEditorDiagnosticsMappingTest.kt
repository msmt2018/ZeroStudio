package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ZeroEditorDiagnosticsMappingTest {

    @Test
    fun mapsErrorSeverityAndUtf16RangeToSoraRegion() {
        val diagnostic = ZeroEditorDiagnostic(
            id = 42L,
            startIndex = 7,
            endIndex = 12,
            severity = ZeroEditorDiagnosticSeverity.ERROR,
            briefMessage = "Invalid expression",
            detailedMessage = "Expected an expression after the assignment operator.",
        )

        val region = diagnostic.toSoraRegion()

        assertEquals(42L, region.id)
        assertEquals(7, region.startIndex)
        assertEquals(12, region.endIndex)
        assertEquals(DiagnosticRegion.SEVERITY_ERROR, region.severity)
        assertNotNull(region.detail)
        assertEquals("Invalid expression", region.detail.briefMessage.toString())
        assertEquals(
            "Expected an expression after the assignment operator.",
            region.detail.detailedMessage.toString(),
        )
    }

    @Test
    fun mapsEverySupportedSeverity() {
        assertEquals(
            DiagnosticRegion.SEVERITY_NONE,
            ZeroEditorDiagnosticSeverity.NONE.soraValue,
        )
        assertEquals(
            DiagnosticRegion.SEVERITY_TYPO,
            ZeroEditorDiagnosticSeverity.TYPO.soraValue,
        )
        assertEquals(
            DiagnosticRegion.SEVERITY_WARNING,
            ZeroEditorDiagnosticSeverity.WARNING.soraValue,
        )
        assertEquals(
            DiagnosticRegion.SEVERITY_ERROR,
            ZeroEditorDiagnosticSeverity.ERROR.soraValue,
        )
    }
}
