package com.zerostudio.idea.actions.compose.catalog

import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import java.util.Collections
import java.util.Locale

@JvmInline
value class ActionComponentId(val value: String) {
    init { require(ID_PATTERN.matches(value)) { "Invalid ActionComponentId: '$value'" } }
    override fun toString(): String = value
    private companion object {
        val ID_PATTERN = Regex("""action\.[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*""")
    }
}

enum class ActionComponentCategory { ACTIONS, MENUS, NAVIGATION, SELECTION, CONTAINMENT, COMMAND }
enum class ActionComponentStatus { PLANNED, IMPLEMENTED, DEPRECATED }
enum class ActionComponentValidation { NOT_COVERED, TEST_SOURCE_PRESENT, CI_VERIFIED }

/**
 * Metadata for one Action-aware Compose component. The catalog records source/test ownership but
 * never instantiates composables or stores slots, callbacks, handlers, state or lifecycle owners.
 */
class ActionComponentDescriptor(
    val id: ActionComponentId,
    val displayName: String,
    val category: ActionComponentCategory,
    val apiVersion: SemanticVersion,
    val status: ActionComponentStatus,
    val validation: ActionComponentValidation,
    val sourcePath: String,
    testPaths: Collection<String> = emptyList(),
    surfaces: Collection<ActionSurface> = emptySet(),
    presentationKinds: Collection<ActionPresentationKind> = emptySet(),
    materialComponentIds: Collection<MaterialComponentId> = emptyList(),
    val notes: String? = null,
) {
    val testPaths: List<String> = immutableList(testPaths)
    val surfaces: Set<ActionSurface> = Collections.unmodifiableSet(surfaces.toSet())
    val presentationKinds: Set<ActionPresentationKind> =
        Collections.unmodifiableSet(presentationKinds.toSet())
    val materialComponentIds: Set<MaterialComponentId> =
        Collections.unmodifiableSet(materialComponentIds.toSet())

    init {
        require(displayName.isNotBlank())
        require(sourcePath.startsWith("src/main/kotlin/") && sourcePath.endsWith(".kt")) {
            "Action component sourcePath must be a Kotlin source path relative to the Compose module"
        }
        require(this.testPaths.all { it.startsWith("src/androidTest/") && it.endsWith(".kt") }) {
            "Action component testPaths must point to Android instrumentation Kotlin sources"
        }
        require(this.testPaths.distinct().size == this.testPaths.size)
        require(notes == null || notes.isNotBlank())
        if (validation != ActionComponentValidation.NOT_COVERED) {
            require(this.testPaths.isNotEmpty()) {
                "Action component '$id' declares test coverage without a test source path"
            }
        }
    }

    internal fun matches(query: String): Boolean {
        val normalized = query.trim().lowercase(Locale.ROOT)
        return id.value.lowercase(Locale.ROOT).contains(normalized) ||
            displayName.lowercase(Locale.ROOT).contains(normalized) ||
            sourcePath.lowercase(Locale.ROOT).contains(normalized)
    }
}

/** Immutable index of Action-aware Compose components present in this module. */
class ActionComponentCatalog private constructor(descriptors: Collection<ActionComponentDescriptor>) {
    private val byId: Map<ActionComponentId, ActionComponentDescriptor>
    val entries: List<ActionComponentDescriptor>

    init {
        val ordered = descriptors.sortedWith(
            compareBy<ActionComponentDescriptor> { it.category.ordinal }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
                .thenBy { it.id.value },
        )
        val index = LinkedHashMap<ActionComponentId, ActionComponentDescriptor>(ordered.size)
        ordered.forEach { descriptor ->
            require(index.putIfAbsent(descriptor.id, descriptor) == null) {
                "Duplicate Action component id '" + descriptor.id + "'"
            }
        }
        byId = Collections.unmodifiableMap(index)
        entries = Collections.unmodifiableList(ordered)
    }

    val size: Int get() = entries.size

    fun find(id: ActionComponentId): ActionComponentDescriptor? = byId[id]

    fun inCategory(category: ActionComponentCategory): List<ActionComponentDescriptor> =
        entries.filter { it.category == category }

    fun forSurface(surface: ActionSurface): List<ActionComponentDescriptor> =
        entries.filter { surface in it.surfaces }

    fun withStatus(status: ActionComponentStatus): List<ActionComponentDescriptor> =
        entries.filter { it.status == status }

    fun search(query: String): List<ActionComponentDescriptor> {
        require(query.isNotBlank()) { "Action component search query cannot be blank" }
        return entries.filter { it.matches(query) }
    }

    companion object {
        fun create(descriptors: Collection<ActionComponentDescriptor>): ActionComponentCatalog =
            ActionComponentCatalog(descriptors)

        /** Snapshot of components that currently exist in this Compose module. */
        fun standard(): ActionComponentCatalog {
            val api = SemanticVersion.parse("1.0.0")
            fun component(
                id: String,
                name: String,
                category: ActionComponentCategory,
                source: String,
                surfaces: Set<ActionSurface> = emptySet(),
                kinds: Set<ActionPresentationKind> = emptySet(),
                tests: List<String> = emptyList(),
                material: Set<String> = emptySet(),
            ) = ActionComponentDescriptor(
                id = ActionComponentId(id),
                displayName = name,
                category = category,
                apiVersion = api,
                status = ActionComponentStatus.IMPLEMENTED,
                validation = if (tests.isEmpty()) {
                    ActionComponentValidation.NOT_COVERED
                } else {
                    ActionComponentValidation.TEST_SOURCE_PRESENT
                },
                sourcePath = source,
                testPaths = tests,
                surfaces = surfaces,
                presentationKinds = kinds,
                materialComponentIds = material.map(::MaterialComponentId),
            )

            return create(
                listOf(
                    component(
                        "action.button", "ActionButton", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionButton.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.QUICK_ACTIONS),
                        kinds = setOf(ActionPresentationKind.BUTTON),
                        material = setOf("material3.button"),
                    ),
                    component(
                        "action.icon-button", "ActionIconButton", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionButton.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.QUICK_ACTIONS),
                        kinds = setOf(ActionPresentationKind.ICON_BUTTON),
                        material = setOf("material3.icon-button"),
                    ),
                    component(
                        "action.list-item", "ActionListItem", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionListItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.CONTEXT_MENU, ActionSurface.COMMAND_PALETTE),
                        kinds = setOf(ActionPresentationKind.LIST_ITEM, ActionPresentationKind.MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionListItemTest.kt"),
                        material = setOf("material3.list-item"),
                    ),
                    component(
                        "action.toolbar", "ActionToolbar", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionToolbar.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.OVERFLOW_MENU),
                    ),
                    component(
                        "action.adaptive-toolbar", "ActionAdaptiveToolbar", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionAdaptiveToolbar.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.OVERFLOW_MENU),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionAdaptiveToolbarTest.kt"),
                        material = setOf("material3.row", "material3.dropdown-menu"),
                    ),
                    component(
                        "action.menu-item", "ActionMenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionMenuItemTest.kt"),
                        material = setOf("material3.dropdown-menu"),
                    ),
                    component(
                        "action.submenu-item", "ActionSubmenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSubmenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionAuxiliaryComponentsTest.kt"),
                        material = setOf("material3.dropdown-menu"),
                    ),
                    component(
                        "action.badge", "ActionBadge", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionBadge.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionAuxiliaryComponentsTest.kt"),
                        material = setOf("material3.badge"),
                    ),
                    component(
                        "action.progress-item", "ActionProgressItem", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionProgressItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.COMMAND_PALETTE),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM, ActionPresentationKind.LIST_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionAuxiliaryComponentsTest.kt"),
                        material = setOf("material3.progress-indicator", "material3.surface"),
                    ),
                    component(
                        "action.status-item", "ActionStatusItem", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionStatusItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.COMMAND_PALETTE),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM, ActionPresentationKind.LIST_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionAuxiliaryComponentsTest.kt"),
                        material = setOf("material3.badge", "material3.surface"),
                    ),
                    component(
                        "action.feedback-menu-item", "ActionFeedbackMenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFeedbackMenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM, ActionPresentationKind.LIST_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionFeedbackMenuItemTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.progress-indicator", "material3.badge"),
                    ),
                    component(
                        "action.checkbox-menu-item", "ActionCheckboxMenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        kinds = setOf(ActionPresentationKind.CHECKBOX_MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionMenuItemTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.checkbox"),
                    ),
                    component(
                        "action.switch-menu-item", "ActionSwitchMenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        kinds = setOf(ActionPresentationKind.SWITCH_MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionMenuItemTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.switch"),
                    ),
                    component(
                        "action.segmented-control", "ActionSegmentedControl", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSegmentedControl.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.QUICK_ACTIONS),
                        kinds = setOf(ActionPresentationKind.SEGMENTED_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionSegmentedControlTest.kt"),
                        material = setOf("material3.segmented-button"),
                    ),
                    component(
                        "action.chip", "ActionChip", ActionComponentCategory.SELECTION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionChip.kt",
                        surfaces = setOf(ActionSurface.TOOLBAR, ActionSurface.QUICK_ACTIONS),
                        kinds = setOf(ActionPresentationKind.CHIP),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionChipTest.kt"),
                        material = setOf("material3.filter-chip"),
                    ),
                    component(
                        "action.radio-menu-item", "ActionRadioMenuItem", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMenuItem.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU, ActionSurface.CONTEXT_MENU),
                        kinds = setOf(ActionPresentationKind.RADIO_MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionMenuItemTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.radio-button"),
                    ),
                    component(
                        "action.overflow-menu", "ActionOverflowMenu", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionOverflowMenu.kt",
                        surfaces = setOf(ActionSurface.OVERFLOW_MENU),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionOverflowMenuTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.icon-button"),
                    ),
                    component(
                        "action.dropdown-menu", "ActionDropdownMenu", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                        surfaces = setOf(ActionSurface.DROPDOWN_MENU, ActionSurface.OVERFLOW_MENU),
                        kinds = setOf(ActionPresentationKind.MENU_ITEM),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionDropdownMenuTest.kt"),
                        material = setOf("material3.dropdown-menu"),
                    ),
                    component(
                        "action.context-menu", "ActionContextMenu", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContextMenu.kt",
                        surfaces = setOf(ActionSurface.CONTEXT_MENU),
                    ),
                    component(
                        "action.selection-toolbar", "ActionSelectionToolbar", ActionComponentCategory.SELECTION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSelectionToolbar.kt",
                        surfaces = setOf(ActionSurface.SELECTION_TOOLBAR),
                    ),
                    component(
                        "action.floating-selection-toolbar", "ActionFloatingToolbar", ActionComponentCategory.SELECTION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbar.kt",
                        surfaces = setOf(ActionSurface.SELECTION_TOOLBAR),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbarTest.kt"),
                    ),
                    component(
                        "action.navigation-bar", "ActionNavigationBar", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationBar.kt",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionNavigationBarTest.kt"),
                        material = setOf("material3.navigation-bar"),
                    ),
                    component(
                        "action.navigation-rail", "ActionNavigationRail", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationRail.kt",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NavigationSurfaceTemplatesTest.kt"),
                        material = setOf("material3.navigation-rail"),
                    ),
                    component(
                        "action.adaptive-navigation-suite", "ActionAdaptiveNavigationSuite", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionAdaptiveNavigationSuite.kt",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionAdaptiveNavigationSuiteTest.kt"),
                        material = setOf("material3.adaptive-navigation"),
                    ),
                    component(
                        "action.navigation-tabs", "ActionNavigationTabs", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationTabs.kt",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionNavigationTabsTest.kt"),
                        material = setOf("material3.tabs", "material3.dropdown-menu", "material3.badge"),
                    ),
                    component(
                        "action.content-state-panel", "ActionContentStatePanel", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContentStatePanel.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplatesTest.kt"),
                        material = setOf("material3.card", "material3.badge", "material3.button", "material3.progress-indicator"),
                    ),
                    component(
                        "action.filter-panel", "ActionFilterPanel", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFilterPanel.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/FilterPanelTemplateTest.kt"),
                        material = setOf("material3.text-field", "material3.chip", "material3.button"),
                    ),
                    component(
                        "action.search-results", "ActionSearchResults", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSearchResults.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SearchResultsTemplateTest.kt"),
                        material = setOf("material3.surface", "material3.text-field", "material3.badge", "material3.progress-indicator", "material3.button"),
                    ),
                    component(
                        "action.properties-inspector", "ActionPropertiesInspector", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionPropertiesInspector.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/PropertiesInspectorTemplateTest.kt"),
                        material = setOf("material3.surface", "material3.list-item", "material3.badge"),
                    ),
                    component(
                        "action.settings-category", "ActionSettingsCategory", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSettingsCategory.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/settings/SettingsTemplatesTest.kt"),
                        material = setOf("material3.list-item", "material3.chip", "material3.divider", "material3.surface"),
                    ),
                    component(
                        "action.settings-detail", "ActionSettingsDetail", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSettingsDetail.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/settings/SettingsTemplatesTest.kt"),
                        material = setOf("material3.list-item", "material3.divider", "material3.surface"),
                    ),
                    component(
                        "action.selection-manager", "ActionSelectionManager", ActionComponentCategory.SELECTION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSelectionManager.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SelectionManagerTemplateTest.kt"),
                        material = setOf("material3.checkbox", "material3.list-item", "material3.surface", "material3.button"),
                    ),
                    component(
                        "action.command-details", "ActionCommandDetails", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionCommandDetails.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/CommandDetailsTemplateTest.kt"),
                        material = setOf("material3.card", "material3.list-item", "material3.progress-indicator", "material3.button"),
                    ),
                    component(
                        "action.form", "ActionForm", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionForm.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/forms/StandardFormTest.kt"),
                        material = setOf("material3.surface", "material3.text-field", "material3.button", "material3.progress-indicator"),
                    ),
                    component(
                        "action.panel", "ActionPanel", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionPanel.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/ActionPanelTemplateTest.kt"),
                        material = setOf("material3.surface", "material3.button", "material3.divider"),
                    ),
                    component(
                        "action.navigation-drawer", "ActionNavigationDrawer", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationDrawer.kt",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionNavigationDrawerTest.kt"),
                        material = setOf("material3.navigation-drawer"),
                    ),
                    component(
                        "action.quick-actions", "ActionQuickActions", ActionComponentCategory.MENUS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionQuickActions.kt",
                        surfaces = setOf(ActionSurface.QUICK_ACTIONS),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionQuickActionsTest.kt"),
                        material = setOf("material3.list-item", "material3.surface"),
                    ),
                    component(
                        "action.command-palette", "ActionCommandPalette", ActionComponentCategory.COMMAND,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionCommandPalette.kt",
                        surfaces = setOf(ActionSurface.COMMAND_PALETTE),
                        kinds = setOf(ActionPresentationKind.COMMAND),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionCommandPaletteTest.kt"),
                    ),
                    component(
                        "action.destructive-confirmation", "ActionDestructiveConfirmationDialog",
                        ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDestructiveConfirmationDialog.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/forms/DestructiveConfirmationTemplateTest.kt"),
                        material = setOf("material3.dialog", "material3.text-field", "material3.button", "material3.progress-indicator", "material3.badge"),
                    ),
                    component(
                        "action.dialog", "ActionDialog", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDialog.kt",
                        material = setOf("material3.dialog"),
                    ),
                    component(
                        "action.confirmation-dialog", "ActionConfirmationDialog", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDialog.kt",
                        material = setOf("material3.dialog"),
                    ),
                    component(
                        "action.dispatched-selection-toolbar", "DispatchedActionSelectionToolbar",
                        ActionComponentCategory.SELECTION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/DispatchedActionSelectionToolbar.kt",
                        surfaces = setOf(ActionSurface.SELECTION_TOOLBAR),
                    ),
                    component(
                        "action.bottom-sheet", "ActionBottomSheet", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionBottomSheet.kt",
                        material = setOf("material3.bottom-sheet"),
                    ),
                    component(
                        "action.tool-window", "ActionToolWindow", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionToolWindow.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.surface", "material3.app-bar", "material3.button"),
                    ),
                    component(
                        "action.side-inspector", "ActionSideInspector", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSideInspector.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.surface", "material3.list-item", "material3.button"),
                    ),
                    component(
                        "action.bottom-sheet-actions", "ActionBottomSheetActions", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionBottomSheetActions.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.bottom-sheet", "material3.list-item", "material3.button"),
                    ),
                    component(
                        "action.dialog-picker", "ActionDialogPicker", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDialogPicker.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.dialog", "material3.search", "material3.checkbox", "material3.radio-button"),
                    ),
                    component(
                        "action.split-pane", "ActionSplitPane", ActionComponentCategory.NAVIGATION,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSplitPane.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.adaptive-layout", "material3.scaffold"),
                    ),
                    component(
                        "action.recent-items", "ActionRecentItems", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionRecentItems.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt"),
                        material = setOf("material3.list-item", "material3.card", "material3.text-field", "material3.button"),
                    ),
                    component(
                        "action.progress-indicator", "ActionProgressIndicator", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionProgressIndicator.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionProgressIndicatorTest.kt"),
                        material = setOf("material3.progress-indicator"),
                    ),
                    component(
                        "action.task-aggregate-summary", "ActionTaskAggregateSummary", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionTaskAggregateSummary.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionTaskAggregateSummaryTest.kt"),
                        material = setOf("material3.progress-indicator", "material3.badge", "material3.surface"),
                    ),
                    component(
                        "action.task-queue-menu", "ActionTaskQueueMenu", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionTaskQueueMenu.kt",
                        surfaces = setOf(ActionSurface.OVERFLOW_MENU),
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/TaskQueueMenuTest.kt"),
                        material = setOf("material3.dropdown-menu", "material3.progress-indicator", "material3.badge", "material3.button"),
                    ),
                    component(
                        "action.feedback-glyph", "ActionFeedbackGlyph", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFeedbackGlyph.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionFeedbackGlyphTest.kt"),
                        material = setOf("material3.badge", "material3.surface"),
                    ),
                    component(
                        "action.status-indicator", "ActionStatusIndicator", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionStatusIndicator.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionFeedbackComponentsTest.kt"),
                        material = setOf("material3.badge", "material3.surface"),
                    ),
                    component(
                        "action.message-card", "ActionMessageCard", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMessageCard.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionFeedbackComponentsTest.kt"),
                        material = setOf("material3.surface", "material3.button"),
                    ),
                    component(
                        "action.notification-center", "ActionNotificationCenter", ActionComponentCategory.ACTIONS,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNotificationCenter.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionNotificationCenterTest.kt"),
                        material = setOf("material3.surface", "material3.card", "material3.badge", "material3.divider", "material3.button"),
                    ),
                    component(
                        "action.tooltip", "ActionTooltip", ActionComponentCategory.CONTAINMENT,
                        "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionTooltip.kt",
                        tests = listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionTooltipTest.kt"),
                        material = setOf("material3.tooltip"),
                    ),
                ),
            )
        }
    }
}

private fun immutableList(values: Collection<String>): List<String> {
    val normalized = values.map(String::trim)
    require(normalized.none(String::isEmpty)) { "Action component paths cannot be blank" }
    return Collections.unmodifiableList(normalized)
}
