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
        val aggregateSummary = catalog.find(ActionComponentId("action.task-aggregate-summary"))
        val taskQueue = catalog.find(ActionComponentId("action.task-queue-menu"))
        val notificationCenter = catalog.find(ActionComponentId("action.notification-center"))
        val floatingSelection = catalog.find(ActionComponentId("action.floating-selection-toolbar"))

        assertNotNull(glyph)
        assertNotNull(menuItem)
        assertNotNull(taskQueue)
        assertNotNull(aggregateSummary)
        assertNotNull(notificationCenter)
        assertNotNull(floatingSelection)
        assertEquals(ActionComponentStatus.IMPLEMENTED, glyph!!.status)
        assertEquals(ActionComponentStatus.IMPLEMENTED, menuItem!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, glyph.validation)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, menuItem.validation)
        assertTrue(glyph.sourcePath.endsWith("/ActionFeedbackGlyph.kt"))
        assertTrue(glyph.testPaths.single().endsWith("/ActionFeedbackGlyphTest.kt"))
        assertTrue(menuItem.sourcePath.endsWith("/ActionFeedbackMenuItem.kt"))
        assertTrue(menuItem.testPaths.single().endsWith("/ActionFeedbackMenuItemTest.kt"))
        assertEquals(ActionComponentStatus.IMPLEMENTED, aggregateSummary!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, aggregateSummary.validation)
        assertTrue(aggregateSummary.sourcePath.endsWith("/ActionTaskAggregateSummary.kt"))
        assertTrue(aggregateSummary.testPaths.single().endsWith("/ActionTaskAggregateSummaryTest.kt"))
        assertEquals(ActionComponentStatus.IMPLEMENTED, taskQueue!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, taskQueue.validation)
        assertTrue(taskQueue.sourcePath.endsWith("/ActionTaskQueueMenu.kt"))
        assertTrue(taskQueue.testPaths.single().endsWith("/TaskQueueMenuTest.kt"))
        assertEquals(ActionComponentStatus.IMPLEMENTED, notificationCenter!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, notificationCenter.validation)
        assertTrue(notificationCenter.sourcePath.endsWith("/ActionNotificationCenter.kt"))
        assertTrue(notificationCenter.testPaths.single().endsWith("/ActionNotificationCenterTest.kt"))
        assertEquals(ActionComponentStatus.IMPLEMENTED, floatingSelection!!.status)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, floatingSelection.validation)
        assertTrue(floatingSelection.sourcePath.endsWith("/ActionFloatingToolbar.kt"))
        assertTrue(floatingSelection.testPaths.single().endsWith("/ActionFloatingToolbarTest.kt"))
        assertTrue(catalog.entries.count { it.id == taskQueue.id } == 1)
        assertTrue(catalog.entries.count { it.id == aggregateSummary.id } == 1)
        assertTrue(catalog.entries.count { it.id == glyph.id } == 1)
        assertTrue(catalog.entries.count { it.id == menuItem.id } == 1)
        assertTrue(catalog.entries.count { it.id == notificationCenter.id } == 1)
    }
}
