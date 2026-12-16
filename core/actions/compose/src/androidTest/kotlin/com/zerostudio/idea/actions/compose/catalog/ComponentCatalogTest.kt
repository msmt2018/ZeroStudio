package com.zerostudio.idea.actions.compose.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComponentCatalogTest {

    @Test
    fun semanticVersionUsesNumericAndPrereleaseOrdering() {
        val alpha = SemanticVersion.parse("2.10.0-alpha.2")
        val beta = SemanticVersion.parse("2.10.0-beta.1")
        val release = SemanticVersion.parse("2.10.0")
        val newerMinor = SemanticVersion.parse("2.11.0")

        assertTrue(alpha < beta)
        assertTrue(beta < release)
        assertTrue(release < newerMinor)
        assertEquals(
            0,
            SemanticVersion.parse("1.2.3+build.9")
                .compareTo(SemanticVersion.parse("1.2.3+build.10")),
        )
        assertTrue(
            SemanticVersion.parse("1.0.0-alpha.999999999999999999999")
                > SemanticVersion.parse("1.0.0-alpha.999999999999999999998"),
        )
    }

    @Test
    fun semanticVersionRejectsMalformedAndSupportsArbitraryPrecisionComponents() {
        assertThrows(IllegalArgumentException::class.java) { SemanticVersion.parse("01.2.3") }
        assertThrows(IllegalArgumentException::class.java) { SemanticVersion.parse("1.2") }
        assertThrows(IllegalArgumentException::class.java) { SemanticVersion.parse("1.2.3-01") }
        assertThrows(IllegalArgumentException::class.java) { SemanticVersion.parse("1.2.3+build..9") }
        assertTrue(
            SemanticVersion.parse("999999999999999999999999.0.0") >
                SemanticVersion.parse("999999999999999999999998.0.0"),
        )
    }

    @Test
    fun composeBomVersionRequiresARealCalendarDate() {
        assertEquals("2026.11.01", ComposeBomVersion.parse("2026.11.01").value)
        assertTrue(ComposeBomVersion.parse("2026.11.01") > ComposeBomVersion.parse("2026.10.01"))
        assertThrows(IllegalArgumentException::class.java) { ComposeBomVersion.parse("0000.01.01") }
        assertThrows(IllegalArgumentException::class.java) { ComposeBomVersion.parse("2026.13.01") }
        assertThrows(IllegalArgumentException::class.java) { ComposeBomVersion.parse("2026.02.30") }
        assertThrows(IllegalArgumentException::class.java) { ComposeBomVersion.parse("2025.02.29") }
        assertEquals("2024.02.29", ComposeBomVersion.parse("2024.02.29").value)
    }

    @Test
    fun materialCatalogIndexesCategoriesAndVersionGatedApis() {
        val version = MaterialComponentVersion.fromVersionCatalog(
            catalogApi = "1.0.0",
            composeBom = "2026.11.01",
            material3 = "1.5.0",
            material3Adaptive = "1.3.0",
            material3AdaptiveNavigationSuite = "1.4.0",
        )
        val catalog = MaterialComponentCatalog.standard(version)

        assertTrue(catalog.size >= 30)
        assertNotNull(catalog.find(MaterialComponentId("material3.navigation-drawer")))
        assertNotNull(catalog.find(MaterialComponentId("material3.adaptive-layout")))
        assertTrue(catalog.inCategory(MaterialComponentCategory.TEXT_INPUTS).isNotEmpty())
        assertTrue(catalog.search("LazyVerticalGrid").any {
            it.id == MaterialComponentId("compose.foundation.lazy")
        })
        assertTrue(catalog.withStatus(CatalogEntryStatus.IMPLEMENTED).isNotEmpty())
        assertTrue(catalog.entries.any { it.stability == MaterialApiStability.VERSION_GATED })
        assertEquals(
            CatalogEntryStatus.IMPLEMENTED,
            catalog.find(MaterialComponentId("material3.adaptive-navigation"))?.status,
        )
        assertEquals(
            CatalogValidationStatus.TEST_SOURCE_PRESENT,
            catalog.find(MaterialComponentId("material3.adaptive-navigation"))?.validation,
        )
        assertEquals(
            "androidx.compose.material3:material3-adaptive-navigation-suite",
            catalog.find(MaterialComponentId("material3.adaptive-navigation"))?.artifact?.coordinate,
        )
        assertTrue(catalog.entries.all { it.version == version })
    }

    @Test
    fun materialCatalogRejectsDuplicateIdsBlankNamesAndMissingAdaptiveVersion() {
        val version = MaterialComponentVersion.fromVersionCatalog(
            catalogApi = "1.0.0",
            composeBom = "2026.11.01",
            material3 = "1.5.0",
        )
        val completeVersion = version.copy(material3Adaptive = SemanticVersion.parse("1.3.0"))
        val completeCatalog = MaterialComponentCatalog.standard(completeVersion)
        val entry = completeCatalog.entries.first()
        assertEquals(
            CatalogEntryStatus.PLANNED,
            completeCatalog.find(MaterialComponentId("material3.adaptive-navigation"))?.status,
        )

        assertThrows(IllegalArgumentException::class.java) {
            MaterialComponentCatalog.create(listOf(entry, entry))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MaterialComponentCatalog.standard(completeVersion).search("  ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MaterialComponentCatalog.standard(completeVersion).find(MaterialComponentId("material3.button"))
                ?.let { existing ->
                    MaterialComponentDescriptor(
                        id = existing.id,
                        category = existing.category,
                        displayName = existing.displayName,
                        artifact = existing.artifact,
                        apiNames = listOf(""),
                        version = completeVersion,
                        stability = existing.stability,
                        status = existing.status,
                        validation = existing.validation,
                        documentationUrl = existing.documentationUrl,
                    )
                }
        }
        assertThrows(IllegalArgumentException::class.java) {
            MaterialComponentCatalog.standard(version)
        }
    }

    @Test
    fun actionCatalogMapsExistingComposeSourcesAndKnownTests() {
        val catalog = ActionComponentCatalog.standard()

        assertNotNull(catalog.find(ActionComponentId("action.dropdown-menu")))
        assertNotNull(catalog.find(ActionComponentId("action.menu-item")))
        assertNotNull(catalog.find(ActionComponentId("action.checkbox-menu-item")))
        assertNotNull(catalog.find(ActionComponentId("action.radio-menu-item")))
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.switch-menu-item"))?.validation,
        )
        assertEquals(
            setOf(ActionPresentationKind.SWITCH_MENU_ITEM),
            catalog.find(ActionComponentId("action.switch-menu-item"))?.presentationKinds,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.segmented-control"))?.validation,
        )
        assertEquals(
            setOf(ActionPresentationKind.SEGMENTED_ITEM),
            catalog.find(ActionComponentId("action.segmented-control"))?.presentationKinds,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.chip"))?.validation,
        )
        assertEquals(
            setOf(ActionPresentationKind.CHIP),
            catalog.find(ActionComponentId("action.chip"))?.presentationKinds,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.menu-item"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.submenu-item"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.badge"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.progress-item"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.status-item"))?.validation,
        )
        assertTrue(catalog.find(ActionComponentId("action.submenu-item"))!!.surfaces.contains(ActionSurface.DROPDOWN_MENU))
        assertTrue(catalog.find(ActionComponentId("action.progress-item"))!!.surfaces.contains(ActionSurface.COMMAND_PALETTE))
        assertNotNull(catalog.find(ActionComponentId("action.overflow-menu")))
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.overflow-menu"))?.validation,
        )
        val form = catalog.find(ActionComponentId("action.form"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, form.validation)
        assertTrue(form.sourcePath.endsWith("/ActionForm.kt"))
        assertTrue(form.testPaths.single().endsWith("/StandardFormTest.kt"))
        assertTrue(form.materialComponentIds.contains(MaterialComponentId("material3.text-field")))
        val commandDetails = catalog.find(ActionComponentId("action.command-details"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, commandDetails.validation)
        assertTrue(commandDetails.sourcePath.endsWith("/ActionCommandDetails.kt"))
        assertTrue(commandDetails.testPaths.single().endsWith("/CommandDetailsTemplateTest.kt"))
        assertTrue(commandDetails.materialComponentIds.contains(MaterialComponentId("material3.progress-indicator")))
        val selectionManager = catalog.find(ActionComponentId("action.selection-manager"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, selectionManager.validation)
        assertTrue(selectionManager.sourcePath.endsWith("/ActionSelectionManager.kt"))
        assertTrue(selectionManager.testPaths.single().endsWith("/SelectionManagerTemplateTest.kt"))
        assertTrue(selectionManager.materialComponentIds.contains(MaterialComponentId("material3.checkbox")))
        val navigationDrawer = catalog.find(ActionComponentId("action.navigation-drawer"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, navigationDrawer.validation)
        assertTrue(navigationDrawer.testPaths.single().endsWith("/ActionNavigationDrawerTest.kt"))
        val navigationRail = catalog.find(ActionComponentId("action.navigation-rail"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, navigationRail.validation)
        assertTrue(navigationRail.testPaths.single().endsWith("/NavigationSurfaceTemplatesTest.kt"))
        val adaptiveNavigation = catalog.find(ActionComponentId("action.adaptive-navigation-suite"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, adaptiveNavigation.validation)
        assertTrue(adaptiveNavigation.sourcePath.endsWith("/ActionAdaptiveNavigationSuite.kt"))
        assertTrue(adaptiveNavigation.testPaths.single().endsWith("/ActionAdaptiveNavigationSuiteTest.kt"))
        assertTrue(adaptiveNavigation.materialComponentIds.contains(MaterialComponentId("material3.adaptive-navigation")))
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.navigation-rail"))?.validation,
        )
        assertNotNull(catalog.find(ActionComponentId("action.navigation-bar")))
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.navigation-tabs"))?.validation,
        )
        assertEquals(
            setOf(ActionSurface.NAVIGATION),
            catalog.find(ActionComponentId("action.navigation-tabs"))?.surfaces,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.content-state-panel"))?.validation,
        )
        val filterPanel = catalog.find(ActionComponentId("action.filter-panel"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, filterPanel.validation)
        assertTrue(filterPanel.sourcePath.endsWith("/ActionFilterPanel.kt"))
        assertTrue(filterPanel.testPaths.single().endsWith("/FilterPanelTemplateTest.kt"))
        val searchResults = catalog.find(ActionComponentId("action.search-results"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, searchResults.validation)
        assertTrue(searchResults.sourcePath.endsWith("/ActionSearchResults.kt"))
        assertTrue(searchResults.testPaths.single().endsWith("/SearchResultsTemplateTest.kt"))
        val propertiesInspector = catalog.find(ActionComponentId("action.properties-inspector"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, propertiesInspector.validation)
        assertTrue(propertiesInspector.sourcePath.endsWith("/ActionPropertiesInspector.kt"))
        assertTrue(propertiesInspector.testPaths.single().endsWith("/PropertiesInspectorTemplateTest.kt"))
        val settingsCategory = catalog.find(ActionComponentId("action.settings-category"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, settingsCategory.validation)
        assertTrue(settingsCategory.sourcePath.endsWith("/ActionSettingsCategory.kt"))
        assertTrue(settingsCategory.testPaths.single().endsWith("/SettingsTemplatesTest.kt"))
        val settingsDetail = catalog.find(ActionComponentId("action.settings-detail"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, settingsDetail.validation)
        assertTrue(settingsDetail.sourcePath.endsWith("/ActionSettingsDetail.kt"))
        assertTrue(settingsDetail.testPaths.single().endsWith("/SettingsTemplatesTest.kt"))
        val actionPanel = catalog.find(ActionComponentId("action.panel"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, actionPanel.validation)
        assertTrue(actionPanel.sourcePath.endsWith("/ActionPanel.kt"))
        assertTrue(actionPanel.testPaths.single().endsWith("/ActionPanelTemplateTest.kt"))
        assertNotNull(catalog.find(ActionComponentId("action.confirmation-dialog")))
        val destructiveConfirmation = catalog.find(ActionComponentId("action.destructive-confirmation"))!!
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, destructiveConfirmation.validation)
        assertTrue(destructiveConfirmation.sourcePath.endsWith("/ActionDestructiveConfirmationDialog.kt"))
        val advancedComponents = mapOf(
            "action.tool-window" to "ActionToolWindow.kt",
            "action.side-inspector" to "ActionSideInspector.kt",
            "action.bottom-sheet-actions" to "ActionBottomSheetActions.kt",
            "action.dialog-picker" to "ActionDialogPicker.kt",
            "action.split-pane" to "ActionSplitPane.kt",
            "action.recent-items" to "ActionRecentItems.kt",
        )
        advancedComponents.forEach { (id, sourceName) ->
            val descriptor = catalog.find(ActionComponentId(id))!!
            assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, descriptor.validation)
            assertTrue(descriptor.sourcePath.endsWith("/" + sourceName))
            assertTrue(descriptor.testPaths.single().endsWith("/AdvancedActionSurfacesTest.kt"))
        }
        assertTrue(destructiveConfirmation.testPaths.single().endsWith("/DestructiveConfirmationTemplateTest.kt"))
        assertNotNull(catalog.find(ActionComponentId("action.dispatched-selection-toolbar")))
        assertNotNull(catalog.find(ActionComponentId("action.progress-indicator")))
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, catalog.find(ActionComponentId("action.status-indicator"))?.validation)
        assertEquals(ActionComponentValidation.TEST_SOURCE_PRESENT, catalog.find(ActionComponentId("action.message-card"))?.validation)
        assertNotNull(catalog.find(ActionComponentId("action.tooltip")))
        assertNotNull(catalog.find(ActionComponentId("action.quick-actions")))
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.quick-actions"))?.validation,
        )
        assertEquals(
            setOf(ActionSurface.QUICK_ACTIONS),
            catalog.find(ActionComponentId("action.quick-actions"))?.surfaces,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.progress-indicator"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.navigation-drawer"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.navigation-bar"))?.validation,
        )
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.find(ActionComponentId("action.tooltip"))?.validation,
        )
        assertEquals(2, catalog.forSurface(ActionSurface.SELECTION_TOOLBAR).size)
        assertEquals(
            ActionComponentValidation.TEST_SOURCE_PRESENT,
            catalog.search("ActionCommandPalette").single().validation,
        )
        assertTrue(catalog.entries.all { it.sourcePath.startsWith("src/main/kotlin/") })
        assertTrue(catalog.entries.none { it.validation == ActionComponentValidation.CI_VERIFIED })
    }

    @Test
    fun actionCatalogRejectsDuplicateIdsAndUnbackedTestCoverage() {
        val descriptor = ActionComponentCatalog.standard().entries.first()

        assertThrows(IllegalArgumentException::class.java) {
            ActionComponentCatalog.create(listOf(descriptor, descriptor))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionComponentDescriptor(
                id = ActionComponentId("action.invalid"),
                displayName = "Invalid",
                category = ActionComponentCategory.ACTIONS,
                apiVersion = SemanticVersion.parse("1.0.0"),
                status = ActionComponentStatus.IMPLEMENTED,
                validation = ActionComponentValidation.CI_VERIFIED,
                sourcePath = "src/main/kotlin/Invalid.kt",
                surfaces = setOf(ActionSurface.TOOLBAR),
            )
        }
    }
}
