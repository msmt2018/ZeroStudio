package com.zerostudio.idea.actions.compose.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionComponentCatalogTest {
    @Test fun feedbackComponentsAreDiscoverableWithProductionSourcesAndTests() {
        val catalog = ActionComponentCatalog.standard()
        val glyph = catalog.find(ActionComponentId("action.feedback-glyph"))
        val menuItem = catalog.find(ActionComponentId("action.feedback-menu-item"))

        assertNotNull(glyph)
        assertNotNull(menuItem)
        assertEquals(ActionComponentStatus.IMPLEMENTED, glyph!!.status)
        assertEquals(ActionComponentStatus.IMPLEMENTED, menuItem!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, glyph.validation)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, menuItem.validation)
        assertTrue(glyph.sourcePath.endsWith("/ActionFeedbackGlyph.kt"))
        assertTrue(glyph.testPaths.single().endsWith("/ActionFeedbackGlyphTest.kt"))
        assertTrue(menuItem.sourcePath.endsWith("/ActionFeedbackMenuItem.kt"))
        assertTrue(menuItem.testPaths.single().endsWith("/ActionFeedbackMenuItemTest.kt"))
        assertTrue(catalog.entries.count { it.id == glyph.id } == 1)
        assertTrue(catalog.entries.count { it.id == menuItem.id } == 1)
    }
}
