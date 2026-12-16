package com.zerostudio.idea.actions.compose.catalog

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionShowcaseScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showcaseStartsWithRunnableActionsPreviewAndOfficialCatalogMetadata() {
        val version = MaterialComponentVersion.fromVersionCatalog(
            catalogApi = "1.0.0",
            composeBom = "2026.11.01",
            material3 = "1.5.0",
            material3Adaptive = "1.3.0",
            material3AdaptiveNavigationSuite = "1.4.0",
        )
        composeRule.setContent {
            ActionShowcaseScreen(
                materialCatalog = MaterialComponentCatalog.standard(version),
            )
        }

        composeRule.onNodeWithText("Component Showcase").assertExists()
        composeRule.onNodeWithText("Interactive preview").assertExists()
        composeRule.onNodeWithText("Open official API documentation").assertExists()
        composeRule.onNodeWithText("Actions").assertExists()
    }

    @Test
    fun templateGalleryExposesInteractiveTemplatePreview() {
        composeRule.setContent {
            ActionShowcaseScreen(
                materialCatalog = MaterialComponentCatalog.standard(
                    MaterialComponentVersion.fromVersionCatalog(
                        catalogApi = "1.0.0",
                        composeBom = "2026.11.01",
                        material3 = "1.5.0",
                    ),
                ),
            )
        }

        composeRule.onNodeWithText("Templates").performClick()
        composeRule.runOnIdle {
            assertTrue(composeRule.onAllNodesWithText("Preview template").fetchSemanticsNodes().isNotEmpty())
        }
    }
}
