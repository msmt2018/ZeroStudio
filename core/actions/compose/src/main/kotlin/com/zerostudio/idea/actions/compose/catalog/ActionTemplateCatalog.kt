package com.zerostudio.idea.actions.compose.catalog

import com.zerostudio.idea.actions.core.model.ActionSurface
import java.util.Collections
import java.util.Locale

/**
 * Immutable discovery index for reusable Action-aware Compose templates.
 *
 * The standard catalog describes the complete planned template family from the component
 * specification. A PLANNED entry is metadata only and must never be treated as an executable
 * template. Implementations are promoted only after their source and test paths exist.
 */
class ActionTemplateCatalog private constructor(definitions: Collection<ActionTemplateDefinition>) {
    private val byId: Map<ActionTemplateId, ActionTemplateDefinition>
    val entries: List<ActionTemplateDefinition>

    init {
        val ordered = definitions.sortedWith(
            compareBy<ActionTemplateDefinition> { it.category.ordinal }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
                .thenBy { it.id.value },
        )
        val index = LinkedHashMap<ActionTemplateId, ActionTemplateDefinition>(ordered.size)
        ordered.forEach { definition ->
            require(index.putIfAbsent(definition.id, definition) == null) {
                "Duplicate Action template id '${definition.id}'"
            }
        }
        byId = Collections.unmodifiableMap(index)
        entries = Collections.unmodifiableList(ordered)
    }

    val size: Int get() = entries.size
    fun find(id: ActionTemplateId): ActionTemplateDefinition? = byId[id]
    fun inCategory(category: ActionTemplateCategory): List<ActionTemplateDefinition> =
        entries.filter { it.category == category }
    fun forSurface(surface: ActionSurface): List<ActionTemplateDefinition> =
        entries.filter { surface in it.surfaces }
    fun withStatus(status: ActionTemplateStatus): List<ActionTemplateDefinition> =
        entries.filter { it.status == status }
    fun withValidation(validation: ActionTemplateValidation): List<ActionTemplateDefinition> =
        entries.filter { it.validation == validation }

    fun search(query: String): List<ActionTemplateDefinition> {
        require(query.isNotBlank()) { "Action template search query cannot be blank" }
        return entries.filter { it.matches(query) }
    }

    companion object {
        private val API_VERSION = SemanticVersion.parse("1.0.0")
        private val STANDARD_PRESETS = setOf(
            ActionTemplatePreset.MATERIAL_STANDARD,
            ActionTemplatePreset.COMPACT_IDE,
            ActionTemplatePreset.COMFORTABLE_TOUCH,
            ActionTemplatePreset.DENSE_DESKTOP,
            ActionTemplatePreset.HIGH_CONTRAST,
            ActionTemplatePreset.REDUCED_MOTION,
        )
        private val STANDARD_FALLBACKS = setOf(
            ActionTemplateFallback.EMPTY,
            ActionTemplateFallback.LOADING,
            ActionTemplateFallback.ERROR,
            ActionTemplateFallback.PERMISSION_DENIED,
            ActionTemplateFallback.OFFLINE,
            ActionTemplateFallback.READ_ONLY,
            ActionTemplateFallback.PARTIAL_SUCCESS,
            ActionTemplateFallback.CONTENT_OVERFLOW,
        )
        private val IMPLEMENTED_TEMPLATE_SOURCES = mapOf(
            "menu.dropdown.standard" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ActionMenuTemplate.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/StandardDropdownMenu.kt",
            ),
            "menu.dropdown.grouped" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ActionMenuTemplate.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/GroupedMenu.kt",
            ),
            "menu.dropdown.checkbox" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ActionMenuTemplate.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/CheckboxMenu.kt",
            ),
            "menu.dropdown.radio" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ActionMenuTemplate.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/RadioMenu.kt",
            ),
            "menu.dropdown.nested" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NestedMenu.kt",
            ),
            "menu.command.palette" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionCommandPalette.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/CommandPaletteTemplate.kt",
            ),
            "menu.multi.action" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/MultiActionMenu.kt",
            ),
            "menu.dropdown.iconText" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ActionMenuTemplate.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/IconTextMenu.kt",
            ),
            "menu.context.editor" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContextMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ContextMenu.kt",
            ),
            "menu.context.fileTree" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContextMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ContextMenu.kt",
            ),
            "menu.context.tab" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDropdownMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContextMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/ContextMenu.kt",
            ),
            "menu.toolbar.overflow" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionAdaptiveToolbar.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionOverflowMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionToolbarLayoutPlanner.kt",
            ),
            "view.message.notice" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionMessageCard.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionMessageTemplate.kt",
            ),
            "view.message.center" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNotificationCenter.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/NotificationCenterTemplate.kt",
            ),
            "view.state.status" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionStatusIndicator.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionProgressIndicator.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionStatusTemplate.kt",
            ),
            "view.empty.error" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContentStatePanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplates.kt",
            ),
            "view.state.permission" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContentStatePanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplates.kt",
            ),
            "view.state.offline" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContentStatePanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplates.kt",
            ),
            "view.state.read-only" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionContentStatePanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplates.kt",
            ),
            "menu.quick.actions" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionQuickActions.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/QuickActionsTemplate.kt",
            ),
            "menu.navigation.drawer" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationDrawer.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NavigationDrawerTemplate.kt",
            ),
            "menu.navigation.rail" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationRail.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NavigationRailTemplate.kt",
            ),
            "menu.navigation.tabs" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationTabs.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NavigationTabsTemplate.kt",
            ),
            "menu.selection.floating" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSelectionToolbar.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbar.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarPositioner.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarTemplate.kt",
            ),
            "view.task.progress" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/TaskProgressPanel.kt",
            ),
            "menu.task.queue" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionTaskQueueMenu.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/TaskQueueMenuTemplate.kt",
            ),
            "view.task.aggregate-summary" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionTaskAggregateSummary.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/TaskAggregateSummaryTemplate.kt",
            ),
            "view.action.panel" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionPanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/ActionPanelTemplate.kt",
            ),
            "view.settings.category" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSettingsCategory.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/settings/SettingsCategoryTemplate.kt",
            ),
            "view.filter.panel" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFilterPanel.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/FilterPanelTemplate.kt",
            ),
            "view.search.results" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSearchResults.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SearchResultsTemplate.kt",
            ),
            "view.inspector.properties" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionPropertiesInspector.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/PropertiesInspectorTemplate.kt",
            ),
            "view.settings.detail" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSettingsDetail.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/settings/SettingsDetailTemplate.kt",
            ),
            "view.selection.manager" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSelectionManager.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SelectionManagerTemplate.kt",
            ),
            "view.command.details" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionCommandDetails.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/CommandDetailsTemplate.kt",
            ),
            "view.form.standard" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionForm.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/forms/StandardForm.kt",
            ),
            "view.confirmation.destructive" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDestructiveConfirmationDialog.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/forms/DestructiveConfirmation.kt",
            ),
            "view.tool.window" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionToolWindow.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/ToolWindowTemplate.kt",
            ),
            "view.side.inspector" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSideInspector.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SideInspectorTemplate.kt",
            ),
            "view.bottom.sheet.actions" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionBottomSheetActions.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/BottomSheetActionsTemplate.kt",
            ),
            "view.dialog.picker" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionDialogPicker.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/forms/DialogPickerTemplate.kt",
            ),
            "view.split.pane" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSplitPane.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SplitPaneTemplate.kt",
            ),
            "view.recent.items" to listOf(
                "src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionRecentItems.kt",
                "src/main/kotlin/com/zerostudio/idea/actions/compose/templates/panels/RecentItemsTemplate.kt",
            ),
        )
        private val IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionMenuTemplateTest.kt",
        )
        private val CONTEXT_MENU_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionContextMenuTemplateTest.kt",
        )
        private val TASK_PROGRESS_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/TaskProgressPanelTest.kt",
        )
        private val SEARCH_RESULTS_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SearchResultsTemplateTest.kt",
        )
        private val SELECTION_MANAGER_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/SelectionManagerTemplateTest.kt",
        )
        private val COMMAND_DETAILS_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/CommandDetailsTemplateTest.kt",
        )
        private val FORM_TEMPLATE_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/forms/StandardFormTest.kt",
        )
        private val DESTRUCTIVE_CONFIRMATION_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/forms/DestructiveConfirmationTemplateTest.kt",
        )
        private val ADVANCED_SURFACES_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/AdvancedActionSurfacesTest.kt",
        )
        private val ACTION_PANEL_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/ActionPanelTemplateTest.kt",
        )
        private val SETTINGS_TEMPLATE_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/settings/SettingsTemplatesTest.kt",
        )
        private val TOOLBAR_OVERFLOW_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionAdaptiveToolbarTest.kt",
        )
        private val ACTION_FEEDBACK_TEMPLATE_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionFeedbackTemplatesTest.kt",
        )
        private val NOTIFICATION_CENTER_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/state/NotificationCenterTemplateTest.kt",
        );
        private val ACTION_CONTENT_STATE_TEMPLATE_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/state/ActionContentStateTemplatesTest.kt",
        )
        private val QUICK_ACTIONS_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionQuickActionsTest.kt",
        )
        private val NAVIGATION_SURFACE_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/NavigationSurfaceTemplatesTest.kt",
        )
        private val NAVIGATION_TABS_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionNavigationTabsTest.kt",
        )
        private val COMMAND_PALETTE_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/ActionCommandPaletteTest.kt",
        )
        private val SELECTION_TOOLBAR_IMPLEMENTATION_TESTS = listOf(
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarTemplateTest.kt",
            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbarTest.kt",
        )

        fun create(definitions: Collection<ActionTemplateDefinition>): ActionTemplateCatalog =
            ActionTemplateCatalog(definitions)

        /**
         * Canonical metadata for all menu and view templates in
         * MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md §5.
         *
         * Entries are promoted only when their production renderer and instrumentation source paths
         * exist. CI_VERIFIED is never assigned here because catalog metadata cannot attest a CI run.
         * Dependencies may point to planned Action components without claiming their availability.
         */
        fun standard(): ActionTemplateCatalog {
            fun action(name: String) = ActionComponentId("action.$name")
            fun material(name: String) = MaterialComponentId("material3.$name")
            fun template(
                id: String,
                category: ActionTemplateCategory,
                name: String,
                description: String,
                surfaces: Set<ActionSurface> = emptySet(),
                actions: Set<String> = emptySet(),
                materials: Set<String> = emptySet(),
                slots: List<ActionTemplateSlotDescriptor> = emptyList(),
                parameters: List<ActionTemplateParameterDescriptor> = emptyList(),
                keywords: Set<String> = emptySet(),
            ) = ActionTemplateDefinition(
                id = ActionTemplateId(id),
                category = category,
                displayName = name,
                description = description,
                apiVersion = API_VERSION,
                status = if (id in IMPLEMENTED_TEMPLATE_SOURCES) {
                    ActionTemplateStatus.IMPLEMENTED
                } else {
                    ActionTemplateStatus.PLANNED
                },
                validation = if (id in IMPLEMENTED_TEMPLATE_SOURCES) {
                    ActionTemplateValidation.TEST_SOURCE_PRESENT
                } else {
                    ActionTemplateValidation.NOT_COVERED
                },
                sourcePaths = if (id in IMPLEMENTED_TEMPLATE_SOURCES) {
                    IMPLEMENTED_TEMPLATE_SOURCES.getValue(id)
                } else {
                    emptyList()
                },
                testPaths = if (id in IMPLEMENTED_TEMPLATE_SOURCES) {
                    when {
                        id == "view.task.progress" -> TASK_PROGRESS_IMPLEMENTATION_TESTS
                        id == "menu.task.queue" -> listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/TaskQueueMenuTest.kt")
                        id == "view.task.aggregate-summary" -> listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/TaskAggregateSummaryTemplateTest.kt")
                        id == "view.action.panel" -> ACTION_PANEL_IMPLEMENTATION_TESTS
                        id == "view.settings.category" || id == "view.settings.detail" -> SETTINGS_TEMPLATE_IMPLEMENTATION_TESTS
                        id == "view.inspector.properties" -> listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/PropertiesInspectorTemplateTest.kt")
                        id == "view.filter.panel" -> listOf("src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/panels/FilterPanelTemplateTest.kt")
                        id == "view.search.results" -> SEARCH_RESULTS_IMPLEMENTATION_TESTS
                        id == "view.selection.manager" -> SELECTION_MANAGER_IMPLEMENTATION_TESTS
                        id == "view.command.details" -> COMMAND_DETAILS_IMPLEMENTATION_TESTS
                        id == "view.form.standard" -> FORM_TEMPLATE_IMPLEMENTATION_TESTS
                        id == "view.confirmation.destructive" -> DESTRUCTIVE_CONFIRMATION_IMPLEMENTATION_TESTS
                        id in setOf("view.tool.window", "view.side.inspector", "view.bottom.sheet.actions",
                            "view.dialog.picker", "view.split.pane", "view.recent.items") ->
                            ADVANCED_SURFACES_IMPLEMENTATION_TESTS
                        id == "menu.toolbar.overflow" -> TOOLBAR_OVERFLOW_IMPLEMENTATION_TESTS
                        id == "view.message.notice" || id == "view.state.status" -> ACTION_FEEDBACK_TEMPLATE_TESTS
                        id == "view.message.center" -> NOTIFICATION_CENTER_IMPLEMENTATION_TESTS
                        id == "view.empty.error" || id == "view.state.permission" ||
                            id == "view.state.offline" || id == "view.state.read-only" ->
                            ACTION_CONTENT_STATE_TEMPLATE_TESTS
                        id == "menu.quick.actions" -> QUICK_ACTIONS_IMPLEMENTATION_TESTS
                        id == "menu.navigation.tabs" -> NAVIGATION_TABS_IMPLEMENTATION_TESTS
                        id == "menu.navigation.drawer" || id == "menu.navigation.rail" ->
                            NAVIGATION_SURFACE_IMPLEMENTATION_TESTS
                        id == "menu.selection.floating" -> SELECTION_TOOLBAR_IMPLEMENTATION_TESTS
                        id == "menu.command.palette" -> COMMAND_PALETTE_IMPLEMENTATION_TESTS
                        id == "menu.multi.action" -> listOf(
                            "src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/MultiActionMenuTest.kt",
                        )
                        id.startsWith("menu.context.") -> CONTEXT_MENU_IMPLEMENTATION_TESTS
                        else -> IMPLEMENTATION_TESTS
                    }
                } else {
                    emptyList()
                },
                actionComponentDependencies = actions.map(::action),
                materialComponentDependencies = materials.map(::material),
                surfaces = surfaces,
                slots = slots,
                parameters = parameters,
                presets = STANDARD_PRESETS,
                fallbacks = STANDARD_FALLBACKS,
                keywords = keywords,
            )

            val headerFooter = listOf(ActionTemplateSlotDescriptor("header"), ActionTemplateSlotDescriptor("footer"))
            val contentStates = listOf(
                ActionTemplateSlotDescriptor("emptyContent"),
                ActionTemplateSlotDescriptor("loadingContent"),
                ActionTemplateSlotDescriptor("errorContent"),
            )
            val searchParameter = ActionTemplateParameterDescriptor(
                "query", ActionTemplateParameterType.SEARCH_QUERY, maxLength = 512,
            )
            val itemLimitParameter = ActionTemplateParameterDescriptor(
                "maxVisibleItems", ActionTemplateParameterType.INTEGER, minimum = 1.0, maximum = 5000.0,
            )

            return create(
                listOf(
                    template(
                        "menu.dropdown.standard", ActionTemplateCategory.MENU, "Standard dropdown",
                        "Anchored Material dropdown with a stable, ordered Action list.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "list-item"),
                        setOf("dropdown-menu"), headerFooter + contentStates, listOf(itemLimitParameter),
                        setOf("dropdown", "anchored", "standard"),
                    ),
                    template(
                        "menu.dropdown.grouped", ActionTemplateCategory.MENU, "Grouped dropdown",
                        "Dropdown with section headers, group boundaries and normalized separators.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "list-item"),
                        setOf("dropdown-menu", "divider"), headerFooter + contentStates,
                        listOf(itemLimitParameter), setOf("groups", "sections", "separator"),
                    ),
                    template(
                        "menu.dropdown.iconText", ActionTemplateCategory.MENU, "Icon and text dropdown",
                        "Command rows with icon, title, supporting text and shortcut metadata.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "list-item"),
                        setOf("dropdown-menu"), headerFooter + contentStates,
                        listOf(ActionTemplateParameterDescriptor("showDescriptions", ActionTemplateParameterType.BOOLEAN),
                            itemLimitParameter), setOf("icons", "description", "shortcut", "command"),
                    ),
                    template(
                        "menu.dropdown.checkbox", ActionTemplateCategory.MENU, "Checkbox dropdown",
                        "Multi-select dropdown whose checked state is projected from the owning state model.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "checkbox-item"),
                        setOf("dropdown-menu", "checkbox"), headerFooter,
                        listOf(ActionTemplateParameterDescriptor("allowSelectAll", ActionTemplateParameterType.BOOLEAN)),
                        setOf("multi-select", "checked", "filter"),
                    ),
                    template(
                        "menu.dropdown.radio", ActionTemplateCategory.MENU, "Radio dropdown",
                        "Single-choice dropdown with a required selected value and explicit commit behavior.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "radio-item"),
                        setOf("dropdown-menu", "radio-button"), headerFooter,
                        listOf(ActionTemplateParameterDescriptor("selectionMode", ActionTemplateParameterType.ENUM,
                            required = true, allowedValues = setOf("single"))), setOf("single-choice", "selection"),
                    ),
                    template(
                        "menu.dropdown.nested", ActionTemplateCategory.MENU, "Nested dropdown",
                        "Nested submenu presentation with bounded depth, stable focus and back navigation.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "submenu"),
                        setOf("dropdown-menu"), headerFooter + contentStates,
                        listOf(ActionTemplateParameterDescriptor("maximumDepth", ActionTemplateParameterType.INTEGER,
                            minimum = 1.0, maximum = 8.0)), setOf("nested", "submenu", "cascading"),
                    ),
                    template(
                        "menu.task.queue", ActionTemplateCategory.MENU, "Task queue menu",
                        "Bounded task queue menu with aggregate progress, explicit status counts and host-owned open/cancel/clear intents.",
                        setOf(ActionSurface.OVERFLOW_MENU), setOf("dropdown-menu", "list-item", "progress-indicator"),
                        setOf("dropdown-menu", "badge", "progress-indicator", "button"),
                        parameters = listOf(
                            ActionTemplateParameterDescriptor("maxVisibleTasks", ActionTemplateParameterType.INTEGER,
                                minimum = 1.0, maximum = 100.0),
                            ActionTemplateParameterDescriptor("progressStyle", ActionTemplateParameterType.ENUM,
                                allowedValues = setOf("LINEAR", "CIRCULAR", "RING", "DOTS")),
                        ),
                        keywords = setOf("task-queue", "background-tasks", "aggregate-progress", "cancel", "build"),
                    ),
                    template(
                        "menu.multi.action", ActionTemplateCategory.MENU, "Multi-action menu",
                        "Reusable command menu that can dispatch successive independent actions without closing.",
                        setOf(ActionSurface.DROPDOWN_MENU), setOf("dropdown-menu", "menu-item", "submenu-item"),
                        setOf("dropdown-menu", "badge", "progress-indicator"), headerFooter,
                        keywords = setOf("multi-action", "commands", "keep-open", "batch-workflow"),
                    ),
                    template(
                        "menu.context.editor", ActionTemplateCategory.MENU, "Editor context menu",
                        "Context menu bound to an immutable editor selection and caret context snapshot.",
                        setOf(ActionSurface.CONTEXT_MENU), setOf("context-menu", "list-item"),
                        setOf("dropdown-menu"), headerFooter + contentStates,
                        keywords = setOf("editor", "caret", "selection", "code"),
                    ),
                    template(
                        "menu.context.fileTree", ActionTemplateCategory.MENU, "File tree context menu",
                        "File and directory context actions with explicit target-kind and permission states.",
                        setOf(ActionSurface.CONTEXT_MENU, ActionSurface.FILE_TREE), setOf("context-menu", "list-item"),
                        setOf("dropdown-menu"), headerFooter + contentStates,
                        keywords = setOf("file", "directory", "project"),
                    ),
                    template(
                        "menu.context.tab", ActionTemplateCategory.MENU, "Tab context menu",
                        "Tab-scoped actions for pinning, splitting, reordering and closing destinations.",
                        setOf(ActionSurface.CONTEXT_MENU, ActionSurface.TAB), setOf("context-menu", "list-item"),
                        setOf("dropdown-menu"), headerFooter, keywords = setOf("tab", "editor", "split", "close"),
                    ),
                    template(
                        "menu.selection.floating", ActionTemplateCategory.MENU, "Floating selection toolbar",
                        "Selection-scoped compact actions anchored to host-provided selection geometry.",
                        setOf(ActionSurface.SELECTION_TOOLBAR),
                        setOf("selection-toolbar", "dispatched-selection-toolbar"),
                        setOf("button", "icon-button"), headerFooter,
                        keywords = setOf("selection", "floating", "text"),
                    ),
                    template(
                        "menu.toolbar.overflow", ActionTemplateCategory.MENU, "Toolbar overflow",
                        "Toolbar action prioritization with an overflow surface for actions that do not fit.",
                        setOf(ActionSurface.TOOLBAR, ActionSurface.OVERFLOW_MENU),
                        setOf("toolbar", "dropdown-menu"), setOf("app-bar", "dropdown-menu"), headerFooter,
                        listOf(ActionTemplateParameterDescriptor("maximumInlineActions", ActionTemplateParameterType.INTEGER,
                            minimum = 0.0, maximum = 32.0)), setOf("overflow", "toolbar", "responsive"),
                    ),
                    template(
                        "menu.command.palette", ActionTemplateCategory.COMMAND, "Command palette",
                        "Searchable, grouped command surface with bounded results and keyboard navigation.",
                        setOf(ActionSurface.COMMAND_PALETTE), setOf("command-palette", "list-item"),
                        setOf("search", "text-field"), headerFooter + contentStates,
                        listOf(searchParameter, itemLimitParameter), setOf("search", "keyboard", "commands"),
                    ),
                    template(
                        "menu.quick.actions", ActionTemplateCategory.MENU, "Quick actions",
                        "Context-aware actions ranked from recent, pinned and currently applicable commands.",
                        setOf(ActionSurface.QUICK_ACTIONS), setOf("button", "list-item"),
                        setOf("button", "list-item"), headerFooter + contentStates,
                        listOf(itemLimitParameter), setOf("recent", "pinned", "frequent"),
                    ),
                    template(
                        "menu.navigation.drawer", ActionTemplateCategory.NAVIGATION, "Navigation drawer",
                        "Adaptive navigation drawer with grouped destinations, badges and selected state.",
                        setOf(ActionSurface.NAVIGATION), setOf("navigation-drawer"),
                        setOf("navigation-drawer"), headerFooter + contentStates,
                        keywords = setOf("navigation", "destinations", "drawer"),
                    ),
                    template(
                        "menu.navigation.rail", ActionTemplateCategory.NAVIGATION, "Navigation rail",
                        "Compact Material navigation rail driven by destination metadata.",
                        setOf(ActionSurface.NAVIGATION), setOf("navigation-rail"),
                        setOf("navigation-rail"), headerFooter, keywords = setOf("navigation", "rail", "tablet", "desktop"),
                    ),
                    template(
                        "menu.navigation.tabs", ActionTemplateCategory.NAVIGATION, "Navigation tabs",
                        "Scrollable or fixed destination tabs with overflow and stable selected identity.",
                        setOf(ActionSurface.NAVIGATION), setOf("navigation-tabs"),
                        setOf("tabs"), headerFooter, keywords = setOf("tabs", "navigation", "destination"),
                    ),

                    template(
                        "view.action.panel", ActionTemplateCategory.PANEL, "Action panel",
                        "Panel with title region, ActionGroup surface and independently hosted content.",
                        actions = setOf("toolbar", "list-item"), materials = setOf("card", "scaffold"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("content", required = true),
                            ActionTemplateSlotDescriptor("leadingContent"), ActionTemplateSlotDescriptor("trailingContent")),
                        keywords = setOf("panel", "actions", "content"),
                    ),
                    template(
                        "view.settings.category", ActionTemplateCategory.NAVIGATION, "Settings category",
                        "Settings category navigation and virtualized settings entries with state-aware controls.",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        actions = setOf("navigation-rail", "list-item"),
                        materials = setOf("navigation-drawer", "list-item", "switch", "checkbox", "slider"),
                        slots = headerFooter + contentStates, keywords = setOf("settings", "preferences", "category"),
                    ),
                    template(
                        "view.settings.detail", ActionTemplateCategory.PANEL, "Settings detail",
                        "Grouped setting sections with descriptions, validation and typed control slots.",
                        materials = setOf("list-item", "text-field", "switch", "checkbox", "slider", "divider"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("content", required = true),
                            ActionTemplateSlotDescriptor("leadingContent"), ActionTemplateSlotDescriptor("trailingContent")),
                        keywords = setOf("settings", "preferences", "detail"),
                    ),
                    template(
                        "view.inspector.properties", ActionTemplateCategory.PANEL, "Properties inspector",
                        "Property inspector with typed editors, validation messages and read-only projections.",
                        materials = setOf("card", "list-item", "text-field", "dropdown-menu"),
                        slots = headerFooter + contentStates + listOf(ActionTemplateSlotDescriptor("detailsContent")),
                        keywords = setOf("inspector", "properties", "attributes"),
                    ),
                    template(
                        "view.filter.panel", ActionTemplateCategory.PANEL, "Filter panel",
                        "Search and filter controls with committed criteria, clear/reset and result count slots.",
                        materials = setOf("search", "chip", "text-field"),
                        slots = headerFooter + contentStates, parameters = listOf(searchParameter),
                        keywords = setOf("filter", "search", "chips"),
                    ),
                    template(
                        "view.search.results", ActionTemplateCategory.PANEL, "Search results",
                        "Grouped, virtualized search results with cancellable query revisions and empty/error states.",
                        actions = setOf("list-item"), materials = setOf("search", "list-item"),
                        slots = headerFooter + contentStates, parameters = listOf(searchParameter, itemLimitParameter),
                        keywords = setOf("search", "results", "query"),
                    ),
                    template(
                        "view.task.aggregate-summary", ActionTemplateCategory.PANEL, "Task aggregate summary",
                        "Accessible aggregate task-state surface with determinate or indeterminate work progress and independent outcome counts.",
                        actions = setOf("progress-indicator", "badge", "card"),
                        materials = setOf("progress-indicator", "badge", "surface"),
                        keywords = setOf("task", "aggregate", "overall-progress", "queue", "completion"),
                    ),
                    template(
                        "view.task.progress", ActionTemplateCategory.PANEL, "Task progress",
                        "Owner-scoped task list with progress, cancellation, terminal result and log entry points.",
                        actions = setOf("list-item", "button"), materials = setOf("progress-indicator", "badge", "card"),
                        slots = headerFooter + contentStates + listOf(ActionTemplateSlotDescriptor("detailsContent")),
                        keywords = setOf("task", "progress", "cancel", "build", "index"),
                    ),
                    template(
                        "view.selection.manager", ActionTemplateCategory.PANEL, "Selection manager",
                        "Multi-selection summary, batch Action surface and virtualized selected-item list.",
                        actions = setOf("list-item", "toolbar"), materials = setOf("checkbox", "list-item", "app-bar"),
                        slots = headerFooter + contentStates, keywords = setOf("selection", "batch", "multi-select"),
                    ),
                    template(
                        "view.command.details", ActionTemplateCategory.PANEL, "Command details",
                        "Command metadata, typed parameter inputs and dispatcher-backed run/cancel actions.",
                        actions = setOf("button", "list-item"), materials = setOf("text-field", "card", "progress-indicator"),
                        slots = headerFooter + contentStates + listOf(
                            ActionTemplateSlotDescriptor("parametersContent"),
                            ActionTemplateSlotDescriptor("detailsContent"),
                        ),
                        keywords = setOf("command", "parameters", "run", "cancel"),
                    ),
                    template(
                        "view.form.standard", ActionTemplateCategory.FORM, "Standard form",
                        "Typed form layout with field validation, IME handling and explicit submit/cancel effects.",
                        materials = setOf("text-field", "button", "divider"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("content", required = true),
                            ActionTemplateSlotDescriptor("leadingContent"), ActionTemplateSlotDescriptor("trailingContent")),
                        parameters = listOf(
                            ActionTemplateParameterDescriptor("submitLabel", ActionTemplateParameterType.STRING, maxLength = 64),
                            ActionTemplateParameterDescriptor("cancelLabel", ActionTemplateParameterType.STRING, maxLength = 64),
                        ), keywords = setOf("form", "validation", "submit"),
                    ),
                    template(
                        "view.confirmation.destructive", ActionTemplateCategory.FORM, "Destructive confirmation",
                        "Explicit destructive confirmation with risk summary, safe default focus and typed result.",
                        actions = setOf("confirmation-dialog"), materials = setOf("dialog", "button"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("detailsContent")),
                        keywords = setOf("confirmation", "delete", "overwrite", "reset"),
                    ),
                    template(
                        "view.message.notice", ActionTemplateCategory.STATE, "Action message",
                        "Severity-aware information, success, warning and error messages with host-owned dismissal and follow-up actions.",
                        materials = setOf("surface", "badge", "button"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("actionContent")),
                        parameters = listOf(ActionTemplateParameterDescriptor(
                            "style", ActionTemplateParameterType.ENUM,
                            allowedValues = setOf("INLINE", "COMPACT", "BANNER", "CARD"),
                        )),
                        keywords = setOf("message", "notice", "success", "warning", "error", "information"),
                    ),
                    template(
                        "view.message.center", ActionTemplateCategory.STATE, "Notification center",
                        "Host-ordered notification collection with unread count, bounded expansion, severity-aware message rows and explicit dismiss/action intents.",
                        materials = setOf("surface", "card", "badge", "divider", "button"),
                        slots = listOf(ActionTemplateSlotDescriptor("actionContent")),
                        parameters = listOf(
                            ActionTemplateParameterDescriptor(
                                "style", ActionTemplateParameterType.ENUM,
                                allowedValues = setOf("STACKED", "COMPACT", "BANNER", "INLINE"),
                            ),
                            ActionTemplateParameterDescriptor(
                                "maxVisibleItems", ActionTemplateParameterType.INTEGER,
                                minimum = 1.0, maximum = 100.0,
                            ),
                            ActionTemplateParameterDescriptor(
                                "maxHeight", ActionTemplateParameterType.DECIMAL,
                                minimum = 1.0, maximum = 4096.0,
                            ),
                        ),
                        keywords = setOf("notification", "message", "inbox", "unread", "dismiss", "notice"),
                    ),
                    template(
                        "view.state.status", ActionTemplateCategory.STATE, "Operation status",
                        "Reusable operation-state card with semantic status colors, selectable progress presentation and host-owned cancel/details actions.",
                        materials = setOf("surface", "badge", "progress-indicator", "button"),
                        slots = headerFooter + listOf(
                            ActionTemplateSlotDescriptor("detailsContent"),
                            ActionTemplateSlotDescriptor("actionsContent"),
                        ),
                        parameters = listOf(
                            ActionTemplateParameterDescriptor("progressStyle", ActionTemplateParameterType.ENUM,
                                allowedValues = setOf("LINEAR", "CIRCULAR", "RING", "DOTS")),
                            ActionTemplateParameterDescriptor("status", ActionTemplateParameterType.ENUM,
                                required = true,
                                allowedValues = setOf("IDLE", "QUEUED", "RUNNING", "INFO", "SUCCESS",
                                    "PARTIAL_SUCCESS", "WARNING", "ERROR", "CANCELLED")),
                        ),
                        keywords = setOf("status", "state", "progress", "running", "completed", "failed", "cancel"),
                    ),
                    template(
                        "view.empty.error", ActionTemplateCategory.STATE, "Empty, loading and error states",
                        "A shared state surface for empty content, indeterminate or determinate loading, failures and host-owned recovery actions.",
                        materials = setOf("card", "surface", "badge", "button", "progress-indicator"),
                        slots = listOf(
                            ActionTemplateSlotDescriptor("leadingContent"),
                            ActionTemplateSlotDescriptor("detailsContent"),
                            ActionTemplateSlotDescriptor("actionsContent"),
                        ),
                        parameters = listOf(
                            ActionTemplateParameterDescriptor("kind", ActionTemplateParameterType.ENUM, required = true,
                                allowedValues = setOf("EMPTY", "LOADING", "ERROR")),
                            ActionTemplateParameterDescriptor("style", ActionTemplateParameterType.ENUM,
                                allowedValues = setOf("INLINE", "CARD", "OUTLINED_CARD")),
                            ActionTemplateParameterDescriptor("progressStyle", ActionTemplateParameterType.ENUM,
                                allowedValues = setOf("LINEAR", "CIRCULAR", "RING", "DOTS")),
                        ),
                        keywords = setOf("empty", "error", "loading", "retry", "progress", "recovery"),
                    ),
                    template(
                        "view.state.permission", ActionTemplateCategory.STATE, "Permission required state",
                        "Access-control state with explicit host-owned permission request and optional alternative actions.",
                        materials = setOf("card", "surface", "badge", "button"),
                        slots = listOf(ActionTemplateSlotDescriptor("detailsContent"), ActionTemplateSlotDescriptor("actionsContent")),
                        keywords = setOf("permission", "access", "authorization", "request"),
                    ),
                    template(
                        "view.state.offline", ActionTemplateCategory.STATE, "Offline state",
                        "Connectivity-aware empty or blocked-content state with explicit retry intent and host-owned network policy.",
                        materials = setOf("card", "surface", "badge", "button"),
                        slots = listOf(ActionTemplateSlotDescriptor("detailsContent"), ActionTemplateSlotDescriptor("actionsContent")),
                        keywords = setOf("offline", "network", "retry", "connectivity"),
                    ),
                    template(
                        "view.state.read-only", ActionTemplateCategory.STATE, "Read-only state",
                        "Read-only content state with explicit host-owned edit-access request and no implicit permission mutation.",
                        materials = setOf("card", "surface", "badge", "button"),
                        slots = listOf(ActionTemplateSlotDescriptor("detailsContent"), ActionTemplateSlotDescriptor("actionsContent")),
                        keywords = setOf("read-only", "locked", "edit-access", "permission"),
                    ),
                    template(
                        "view.tool.window", ActionTemplateCategory.PANEL, "Tool window",
                        "Dockable tool-window frame with title actions, content, status and host-owned docking behavior.",
                        actions = setOf("tool-window", "toolbar", "list-item"), materials = setOf("app-bar", "surface", "scaffold"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("content", required = true),
                            ActionTemplateSlotDescriptor("leadingContent"), ActionTemplateSlotDescriptor("trailingContent")),
                        keywords = setOf("tool-window", "dock", "panel"),
                    ),
                    template(
                        "view.side.inspector", ActionTemplateCategory.PANEL, "Side inspector",
                        "Collapsible side inspector with grouped details and adaptive width behavior.",
                        actions = setOf("side-inspector", "list-item"), materials = setOf("card", "list-item", "divider"),
                        slots = headerFooter + listOf(ActionTemplateSlotDescriptor("content", required = true)),
                        keywords = setOf("side-panel", "inspector", "adaptive"),
                    ),
                    template(
                        "view.bottom.sheet.actions", ActionTemplateCategory.PANEL, "Bottom sheet actions",
                        "Modal action sheet with stable Action tree, host-controlled SheetState and dismiss reasons.",
                        actions = setOf("bottom-sheet-actions", "bottom-sheet", "list-item"), materials = setOf("bottom-sheet", "list-item"),
                        slots = headerFooter + contentStates, keywords = setOf("bottom-sheet", "modal", "actions"),
                    ),
                    template(
                        "view.dialog.picker", ActionTemplateCategory.FORM, "Dialog picker",
                        "Searchable single- or multi-select picker with staged edits and explicit commit/cancel.",
                        actions = setOf("dialog-picker", "dialog", "list-item"),
                        materials = setOf("dialog", "search", "checkbox", "radio-button"),
                        slots = headerFooter + contentStates,
                        parameters = listOf(
                            ActionTemplateParameterDescriptor("selectionMode", ActionTemplateParameterType.ENUM,
                                required = true, allowedValues = setOf("single", "multiple")),
                            searchParameter, itemLimitParameter,
                        ), keywords = setOf("picker", "dialog", "select", "search"),
                    ),
                    template(
                        "view.split.pane", ActionTemplateCategory.NAVIGATION, "Split pane",
                        "Adaptive master-detail layout with independently retained pane state and destination identity.",
                        surfaces = setOf(ActionSurface.NAVIGATION),
                        actions = setOf("split-pane"), materials = setOf("adaptive-layout", "scaffold"),
                        slots = listOf(ActionTemplateSlotDescriptor("primaryPane", required = true),
                            ActionTemplateSlotDescriptor("secondaryPane", required = true),
                            ActionTemplateSlotDescriptor("tertiaryPane")),
                        parameters = listOf(ActionTemplateParameterDescriptor("paneCount", ActionTemplateParameterType.INTEGER,
                            minimum = 2.0, maximum = 3.0)),
                        keywords = setOf("adaptive", "split", "master-detail", "large-screen"),
                    ),
                    template(
                        "view.recent.items", ActionTemplateCategory.PANEL, "Recent items",
                        "Recent and pinned destinations with stable ordering and explicit remove/unpin actions.",
                        actions = setOf("recent-items", "list-item", "button"), materials = setOf("list-item", "card"),
                        slots = headerFooter + contentStates, parameters = listOf(itemLimitParameter),
                        keywords = setOf("recent", "history", "pinned"),
                    ),
                ),
            )
        }
    }
}
