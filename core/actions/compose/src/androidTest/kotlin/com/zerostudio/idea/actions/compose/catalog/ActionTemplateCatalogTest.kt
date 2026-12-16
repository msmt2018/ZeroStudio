package com.zerostudio.idea.actions.compose.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.core.model.ActionSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActionTemplateCatalogTest {

    @Test
    fun standardCatalogContainsTheCompleteDocumentedTemplateSet() {
        val catalog = ActionTemplateCatalog.standard()

        assertEquals(43, catalog.size)
        assertNotNull(catalog.find(ActionTemplateId("menu.dropdown.standard")))
        assertNotNull(catalog.find(ActionTemplateId("menu.dropdown.iconText")))
        assertNotNull(catalog.find(ActionTemplateId("menu.dropdown.radio")))
        val aggregateSummary = catalog.find(ActionTemplateId("view.task.aggregate-summary"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, aggregateSummary.status)
        assertTrue(aggregateSummary.sourcePaths.any { it.endsWith("/ActionTaskAggregateSummary.kt") })
        assertTrue(aggregateSummary.sourcePaths.any { it.endsWith("/TaskAggregateSummaryTemplate.kt") })
        assertTrue(aggregateSummary.testPaths.single().endsWith("/TaskAggregateSummaryTemplateTest.kt"))
        val taskQueue = catalog.find(ActionTemplateId("menu.task.queue"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, taskQueue.status)
        assertTrue(taskQueue.sourcePaths.any { it.endsWith("/ActionTaskQueueMenu.kt") })
        assertTrue(taskQueue.sourcePaths.any { it.endsWith("/TaskQueueMenuTemplate.kt") })
        assertTrue(taskQueue.testPaths.single().endsWith("/TaskQueueMenuTest.kt"))
        assertTrue(ActionSurface.OVERFLOW_MENU in taskQueue.surfaces)
        val multiAction = catalog.find(ActionTemplateId("menu.multi.action"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, multiAction.status)
        assertTrue(multiAction.sourcePaths.any { it.endsWith("/MultiActionMenu.kt") })
        assertTrue(multiAction.testPaths.single().endsWith("/MultiActionMenuTest.kt"))
        assertTrue(ActionSurface.DROPDOWN_MENU in multiAction.surfaces)
        val commandPalette = catalog.find(ActionTemplateId("menu.command.palette"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, commandPalette.status)
        assertTrue(commandPalette.sourcePaths.any { it.endsWith("/ActionCommandPalette.kt") })
        assertTrue(commandPalette.sourcePaths.any { it.endsWith("/CommandPaletteTemplate.kt") })
        assertTrue(commandPalette.testPaths.single().endsWith("/ActionCommandPaletteTest.kt"))
        assertTrue(ActionSurface.COMMAND_PALETTE in commandPalette.surfaces)
        assertNotNull(catalog.find(ActionTemplateId("menu.context.fileTree")))
        val navigationDrawer = catalog.find(ActionTemplateId("menu.navigation.drawer"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, navigationDrawer.status)
        assertTrue(navigationDrawer.sourcePaths.any { it.endsWith("/ActionNavigationDrawer.kt") })
        assertTrue(navigationDrawer.sourcePaths.any { it.endsWith("/NavigationDrawerTemplate.kt") })
        assertTrue(navigationDrawer.testPaths.single().endsWith("/NavigationSurfaceTemplatesTest.kt"))
        val navigationRail = catalog.find(ActionTemplateId("menu.navigation.rail"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, navigationRail.status)
        assertTrue(navigationRail.sourcePaths.any { it.endsWith("/ActionNavigationRail.kt") })
        assertTrue(navigationRail.sourcePaths.any { it.endsWith("/NavigationRailTemplate.kt") })
        assertTrue(navigationRail.testPaths.single().endsWith("/NavigationSurfaceTemplatesTest.kt"))
        val navigationTabs = catalog.find(ActionTemplateId("menu.navigation.tabs"))!!
        val floatingSelection = catalog.find(ActionTemplateId("menu.selection.floating"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, floatingSelection.status)
        assertTrue(floatingSelection.sourcePaths.any { it.endsWith("/ActionSelectionToolbar.kt") })
        assertTrue(floatingSelection.sourcePaths.any { it.endsWith("/ActionFloatingToolbar.kt") })
        assertTrue(floatingSelection.sourcePaths.any { it.endsWith("/FloatingSelectionToolbarPositioner.kt") })
        assertTrue(floatingSelection.sourcePaths.any { it.endsWith("/FloatingSelectionToolbarTemplate.kt") })
        assertTrue(floatingSelection.testPaths.any { it.endsWith("/FloatingSelectionToolbarTemplateTest.kt") })
        assertTrue(floatingSelection.testPaths.any { it.endsWith("/ActionFloatingToolbarTest.kt") })
        assertTrue(ActionSurface.SELECTION_TOOLBAR in floatingSelection.surfaces)
        assertEquals(ActionTemplateStatus.IMPLEMENTED, navigationTabs.status)
        assertTrue(navigationTabs.sourcePaths.any { it.endsWith("/ActionNavigationTabs.kt") })
        assertTrue(navigationTabs.sourcePaths.any { it.endsWith("/NavigationTabsTemplate.kt") })
        assertTrue(navigationTabs.testPaths.single().endsWith("/ActionNavigationTabsTest.kt"))
        val actionPanel = catalog.find(ActionTemplateId("view.action.panel"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, actionPanel.status)
        assertTrue(actionPanel.sourcePaths.any { it.endsWith("/ActionPanel.kt") })
        assertTrue(actionPanel.sourcePaths.any { it.endsWith("/ActionPanelTemplate.kt") })
        assertTrue(actionPanel.testPaths.single().endsWith("/ActionPanelTemplateTest.kt"))
        val settingsCategory = catalog.find(ActionTemplateId("view.settings.category"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, settingsCategory.status)
        assertTrue(settingsCategory.sourcePaths.any { it.endsWith("/ActionSettingsCategory.kt") })
        assertTrue(settingsCategory.sourcePaths.any { it.endsWith("/SettingsCategoryTemplate.kt") })
        assertTrue(settingsCategory.testPaths.single().endsWith("/SettingsTemplatesTest.kt"))
        val settingsDetail = catalog.find(ActionTemplateId("view.settings.detail"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, settingsDetail.status)
        assertTrue(settingsDetail.sourcePaths.any { it.endsWith("/ActionSettingsDetail.kt") })
        assertTrue(settingsDetail.sourcePaths.any { it.endsWith("/SettingsDetailTemplate.kt") })
        assertTrue(settingsDetail.testPaths.single().endsWith("/SettingsTemplatesTest.kt"))
        assertNotNull(catalog.find(ActionTemplateId("menu.toolbar.overflow")))
        assertEquals(ActionTemplateStatus.IMPLEMENTED, catalog.find(ActionTemplateId("menu.toolbar.overflow"))?.status)
        assertTrue(catalog.find(ActionTemplateId("menu.toolbar.overflow"))!!.sourcePaths.any { it.endsWith("/ActionAdaptiveToolbar.kt") })
        assertNotNull(catalog.find(ActionTemplateId("view.message.notice")))
        val notificationCenter = catalog.find(ActionTemplateId("view.message.center"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, notificationCenter.status)
        assertTrue(notificationCenter.sourcePaths.any { it.endsWith("/ActionNotificationCenter.kt") })
        assertTrue(notificationCenter.sourcePaths.any { it.endsWith("/NotificationCenterTemplate.kt") })
        assertTrue(notificationCenter.testPaths.single().endsWith("/NotificationCenterTemplateTest.kt"))
        assertTrue(notificationCenter.description.contains("unread count"))
        assertEquals(1.0, notificationCenter.parameters.single { it.name == "maxVisibleItems" }.minimum!!, 0.0)
        assertEquals(100.0, notificationCenter.parameters.single { it.name == "maxVisibleItems" }.maximum!!, 0.0)
        assertEquals(1.0, notificationCenter.parameters.single { it.name == "maxHeight" }.minimum!!, 0.0)
        assertEquals(4096.0, notificationCenter.parameters.single { it.name == "maxHeight" }.maximum!!, 0.0)
        assertNotNull(catalog.find(ActionTemplateId("view.state.status")))
        val emptyError = catalog.find(ActionTemplateId("view.empty.error"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, emptyError.status)
        assertTrue(emptyError.sourcePaths.any { it.endsWith("/ActionContentStatePanel.kt") })
        assertTrue(emptyError.sourcePaths.any { it.endsWith("/ActionContentStateTemplates.kt") })
        assertTrue(emptyError.testPaths.single().endsWith("/ActionContentStateTemplatesTest.kt"))
        listOf("permission", "offline", "read-only").forEach { state ->
            val template = catalog.find(ActionTemplateId("view.state.$state"))!!
            assertEquals(ActionTemplateStatus.IMPLEMENTED, template.status)
            assertTrue(template.sourcePaths.any { it.endsWith("/ActionContentStateTemplates.kt") })
            assertTrue(template.testPaths.single().endsWith("/ActionContentStateTemplatesTest.kt"))
        }
        val quickActions = catalog.find(ActionTemplateId("menu.quick.actions"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, quickActions.status)
        assertTrue(quickActions.sourcePaths.any { it.endsWith("/ActionQuickActions.kt") })
        assertTrue(quickActions.sourcePaths.any { it.endsWith("/QuickActionsTemplate.kt") })
        assertTrue(quickActions.testPaths.single().endsWith("/ActionQuickActionsTest.kt"))
        assertTrue(ActionSurface.QUICK_ACTIONS in quickActions.surfaces)
        assertNotNull(catalog.find(ActionTemplateId("view.task.progress")))
        val taskProgress = catalog.find(ActionTemplateId("view.task.progress"))!!
        assertTrue(taskProgress.sourcePaths.single().endsWith("/TaskProgressPanel.kt"))
        assertTrue(taskProgress.testPaths.single().endsWith("/TaskProgressPanelTest.kt"))
        val destructiveConfirmation = catalog.find(ActionTemplateId("view.confirmation.destructive"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, destructiveConfirmation.status)
        assertTrue(destructiveConfirmation.sourcePaths.any { it.endsWith("/ActionDestructiveConfirmationDialog.kt") })
        assertTrue(destructiveConfirmation.sourcePaths.any { it.endsWith("/DestructiveConfirmation.kt") })
        assertTrue(destructiveConfirmation.testPaths.single().endsWith("/DestructiveConfirmationTemplateTest.kt"))
        val commandDetails = catalog.find(ActionTemplateId("view.command.details"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, commandDetails.status)
        assertTrue(commandDetails.sourcePaths.any { it.endsWith("/ActionCommandDetails.kt") })
        assertTrue(commandDetails.sourcePaths.any { it.endsWith("/CommandDetailsTemplate.kt") })
        assertTrue(commandDetails.testPaths.single().endsWith("/CommandDetailsTemplateTest.kt"))
        val standardForm = catalog.find(ActionTemplateId("view.form.standard"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, standardForm.status)
        assertTrue(standardForm.sourcePaths.any { it.endsWith("/ActionForm.kt") })
        assertTrue(standardForm.sourcePaths.any { it.endsWith("/StandardForm.kt") })
        assertTrue(standardForm.testPaths.single().endsWith("/StandardFormTest.kt"))
        val selectionManager = catalog.find(ActionTemplateId("view.selection.manager"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, selectionManager.status)
        assertTrue(selectionManager.sourcePaths.any { it.endsWith("/ActionSelectionManager.kt") })
        assertTrue(selectionManager.sourcePaths.any { it.endsWith("/SelectionManagerTemplate.kt") })
        assertTrue(selectionManager.testPaths.single().endsWith("/SelectionManagerTemplateTest.kt"))
        val advanced = mapOf(
            "view.tool.window" to "ToolWindowTemplate.kt",
            "view.side.inspector" to "SideInspectorTemplate.kt",
            "view.bottom.sheet.actions" to "BottomSheetActionsTemplate.kt",
            "view.dialog.picker" to "DialogPickerTemplate.kt",
            "view.split.pane" to "SplitPaneTemplate.kt",
            "view.recent.items" to "RecentItemsTemplate.kt",
        )
        advanced.forEach { (id, sourceName) ->
            val definition = catalog.find(ActionTemplateId(id))!!
            assertEquals(ActionTemplateStatus.IMPLEMENTED, definition.status)
            assertTrue(definition.sourcePaths.any { it.endsWith(sourceName) })
            assertTrue(definition.testPaths.single().endsWith("AdvancedActionSurfacesTest.kt"))
        }
        assertEquals(7, catalog.forSurface(ActionSurface.DROPDOWN_MENU).size)
        assertEquals(3, catalog.forSurface(ActionSurface.CONTEXT_MENU).size)
    }

    @Test
    fun standardCatalogDoesNotClaimUnimplementedTemplatesAreAvailable() {
        val catalog = ActionTemplateCatalog.standard()

        assertEquals(0, catalog.withStatus(ActionTemplateStatus.PLANNED).size)
        assertEquals(43, catalog.withStatus(ActionTemplateStatus.IMPLEMENTED).size)
        assertEquals(0, catalog.withValidation(ActionTemplateValidation.NOT_COVERED).size)
        assertEquals(43, catalog.withValidation(ActionTemplateValidation.TEST_SOURCE_PRESENT).size)
        assertTrue(catalog.find(ActionTemplateId("view.filter.panel"))!!.sourcePaths.any { it.endsWith("FilterPanelTemplate.kt") })
        assertTrue(catalog.find(ActionTemplateId("view.filter.panel"))!!.testPaths.single().endsWith("FilterPanelTemplateTest.kt"))
        val searchResults = catalog.find(ActionTemplateId("view.search.results"))!!
        assertEquals(ActionTemplateStatus.IMPLEMENTED, searchResults.status)
        assertTrue(searchResults.sourcePaths.any { it.endsWith("ActionSearchResults.kt") })
        assertTrue(searchResults.sourcePaths.any { it.endsWith("SearchResultsTemplate.kt") })
        assertTrue(searchResults.testPaths.single().endsWith("SearchResultsTemplateTest.kt"))
        assertTrue(catalog.find(ActionTemplateId("view.inspector.properties"))!!.sourcePaths.any { it.endsWith("PropertiesInspectorTemplate.kt") })
        assertTrue(catalog.find(ActionTemplateId("view.inspector.properties"))!!.testPaths.single().endsWith("PropertiesInspectorTemplateTest.kt"))
        assertTrue(catalog.withStatus(ActionTemplateStatus.IMPLEMENTED).all {
            it.sourcePaths.isNotEmpty() && it.testPaths.size == 1
        })
        assertFalse(catalog.entries.any { it.validation == ActionTemplateValidation.CI_VERIFIED })
    }

    @Test
    fun catalogSupportsCategorySurfaceStatusAndDependencySearch() {
        val catalog = ActionTemplateCatalog.standard()

        assertTrue(catalog.inCategory(ActionTemplateCategory.FORM).any {
            it.id == ActionTemplateId("view.form.standard")
        })
        assertTrue(catalog.forSurface(ActionSurface.CONTEXT_MENU).any {
            it.id == ActionTemplateId("menu.context.editor")
        })
        assertTrue(catalog.search("master-detail").any {
            it.id == ActionTemplateId("view.split.pane")
        })
        assertTrue(catalog.search("action.navigation-drawer").any {
            it.id == ActionTemplateId("menu.navigation.drawer")
        })
        assertThrows(IllegalArgumentException::class.java) { catalog.search("  ") }
    }

    @Test
    fun catalogRejectsDuplicateTemplateIds() {
        val descriptor = ActionTemplateCatalog.standard().entries.first()

        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateCatalog.create(listOf(descriptor, descriptor))
        }
    }

    @Test
    fun definitionCopiesMutableCollectionsAndEnforcesImplementationEvidence() {
        val mutableKeywords = mutableListOf("first")
        val mutableSlots = mutableListOf(ActionTemplateSlotDescriptor("header"))
        val definition = ActionTemplateDefinition(
            id = ActionTemplateId("view.contract.test"),
            category = ActionTemplateCategory.PANEL,
            displayName = "Contract test",
            description = "Verifies immutable template metadata.",
            apiVersion = SemanticVersion.parse("1.0.0"),
            status = ActionTemplateStatus.PLANNED,
            validation = ActionTemplateValidation.NOT_COVERED,
            slots = mutableSlots,
            presets = setOf(ActionTemplatePreset.MATERIAL_STANDARD),
            keywords = mutableKeywords,
        )

        mutableKeywords += "second"
        mutableSlots += ActionTemplateSlotDescriptor("footer")

        assertEquals(setOf("first"), definition.keywords)
        assertEquals(listOf("header"), definition.slots.map(ActionTemplateSlotDescriptor::name))

        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateDefinition(
                id = ActionTemplateId("view.missing.source"),
                category = ActionTemplateCategory.PANEL,
                displayName = "Missing source",
                description = "An implemented template must have implementation sources.",
                apiVersion = SemanticVersion.parse("1.0.0"),
                status = ActionTemplateStatus.IMPLEMENTED,
                validation = ActionTemplateValidation.NOT_COVERED,
                presets = setOf(ActionTemplatePreset.MATERIAL_STANDARD),
            )
        }
    }

    @Test
    fun parameterContractsRejectInvalidTypeSpecificConstraints() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateParameterDescriptor("mode", ActionTemplateParameterType.ENUM)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateParameterDescriptor(
                "count",
                ActionTemplateParameterType.INTEGER,
                minimum = 10.0,
                maximum = 1.0,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateParameterDescriptor("flag", ActionTemplateParameterType.BOOLEAN, maxLength = 8)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateParameterDescriptor(
                "mode",
                ActionTemplateParameterType.ENUM,
                allowedValues = listOf("single", "single"),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateParameterDescriptor(
                "count",
                ActionTemplateParameterType.INTEGER,
                minimum = 1.5,
            )
        }
    }

    @Test
    fun validationLevelsRequireCorrespondingTestAndImplementationPaths() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionTemplateDefinition(
                id = ActionTemplateId("view.test.without.tests"),
                category = ActionTemplateCategory.PANEL,
                displayName = "No tests",
                description = "Validation cannot be asserted without test source paths.",
                apiVersion = SemanticVersion.parse("1.0.0"),
                status = ActionTemplateStatus.PLANNED,
                validation = ActionTemplateValidation.TEST_SOURCE_PRESENT,
                presets = setOf(ActionTemplatePreset.MATERIAL_STANDARD),
            )
        }

        val verified = ActionTemplateDefinition(
            id = ActionTemplateId("view.test.verified"),
            category = ActionTemplateCategory.PANEL,
            displayName = "Verified metadata",
            description = "A verified entry must carry source and test ownership.",
            apiVersion = SemanticVersion.parse("1.0.0"),
            status = ActionTemplateStatus.IMPLEMENTED,
            validation = ActionTemplateValidation.CI_VERIFIED,
            sourcePaths = listOf("src/main/kotlin/com/example/Template.kt"),
            testPaths = listOf("src/androidTest/kotlin/com/example/TemplateTest.kt"),
            presets = setOf(ActionTemplatePreset.MATERIAL_STANDARD),
        )
        assertEquals(ActionTemplateValidation.CI_VERIFIED, verified.validation)
    }

    @Test
    fun templateIdsRejectWrongNamespaceAndMalformedSegments() {
        assertThrows(IllegalArgumentException::class.java) { ActionTemplateId("template.menu.standard") }
        assertThrows(IllegalArgumentException::class.java) { ActionTemplateId("menu..standard") }
        assertThrows(IllegalArgumentException::class.java) { ActionTemplateId("menu/standard") }
    }
}
