package com.zerostudio.idea.actions.compose.catalog

import java.util.Collections
import java.util.Locale

@JvmInline
value class MaterialComponentId(val value: String) {
    init { require(ID_PATTERN.matches(value)) { "Invalid MaterialComponentId: '$value'" } }
    override fun toString(): String = value
    private companion object {
        val ID_PATTERN = Regex("""material3\.[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*|compose\.[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*""")
    }
}

enum class MaterialComponentCategory {
    ACTIONS, COMMUNICATION, CONTAINMENT, NAVIGATION, SELECTION, TEXT_INPUTS, LAYOUT, INTERACTION,
}

enum class MaterialComponentArtifact(val coordinate: String) {
    MATERIAL3("androidx.compose.material3:material3"),
    MATERIAL3_ADAPTIVE("androidx.compose.material3.adaptive:adaptive"),
    MATERIAL3_ADAPTIVE_NAVIGATION_SUITE("androidx.compose.material3:material3-adaptive-navigation-suite"),
    FOUNDATION("androidx.compose.foundation:foundation"),
    COMPOSE_UI("androidx.compose.ui:ui"),
}

enum class MaterialApiStability { STABLE, EXPERIMENTAL, VERSION_GATED, DEPRECATED }
enum class CatalogEntryStatus { PLANNED, IMPLEMENTED, DEPRECATED }
enum class CatalogValidationStatus { NOT_COVERED, TEST_SOURCE_PRESENT, CI_VERIFIED }

/**
 * Versioned metadata for one official Material 3 or Compose UI component family.
 *
 * [status] describes this catalog record, not whether ZeroStudio has an Action wrapper for the
 * underlying Material component. Wrapper implementation is tracked by [ActionComponentCatalog].
 */
class MaterialComponentDescriptor(
    val id: MaterialComponentId,
    val category: MaterialComponentCategory,
    val displayName: String,
    val artifact: MaterialComponentArtifact,
    apiNames: Collection<String>,
    val version: MaterialComponentVersion,
    val stability: MaterialApiStability,
    val status: CatalogEntryStatus,
    val validation: CatalogValidationStatus,
    optInAnnotations: Collection<String> = emptyList(),
    val documentationUrl: String,
    val notes: String? = null,
) {
    val apiNames: List<String> = immutableStrings(apiNames)
    val optInAnnotations: Set<String> = Collections.unmodifiableSet(
        optInAnnotations.map(String::trim).also { values ->
            require(values.none(String::isEmpty)) { "Opt-in annotations cannot contain blank values" }
        }.toSortedSet(),
    )

    init {
        require(displayName.isNotBlank())
        require(this.apiNames.isNotEmpty()) { "Material component '$id' must declare API names" }
        require(artifact != MaterialComponentArtifact.MATERIAL3_ADAPTIVE || version.material3Adaptive != null) {
            "Material 3 Adaptive component '$id' requires an explicit adaptive artifact version"
        }
        require(
            artifact != MaterialComponentArtifact.MATERIAL3_ADAPTIVE_NAVIGATION_SUITE ||
                version.material3AdaptiveNavigationSuite != null || status == CatalogEntryStatus.PLANNED,
        ) {
            "Material 3 Navigation Suite component '$id' requires its artifact version or PLANNED status"
        }
        require(documentationUrl.startsWith("https://developer.android.com/")) {
            "Material component documentation must use an official Android Developers URL"
        }
        require(notes == null || notes.isNotBlank())
        if (stability == MaterialApiStability.EXPERIMENTAL) {
            require(this.optInAnnotations.isNotEmpty()) {
                "Experimental component '$id' must declare its opt-in annotation"
            }
        } else {
            require(this.optInAnnotations.isEmpty()) {
                "Only experimental component entries may declare opt-in annotations"
            }
        }
    }

    internal fun matches(query: String): Boolean {
        val normalized = query.trim().lowercase(Locale.ROOT)
        return id.value.lowercase(Locale.ROOT).contains(normalized) ||
            displayName.lowercase(Locale.ROOT).contains(normalized) ||
            apiNames.any { it.lowercase(Locale.ROOT).contains(normalized) }
    }
}

/**
 * Immutable indexed catalog of UI primitives. It stores metadata only; it is not an Action or
 * provider registry and never retains callbacks, Composable lambdas, runtime state or UI owners.
 */
class MaterialComponentCatalog private constructor(descriptors: Collection<MaterialComponentDescriptor>) {
    private val byId: Map<MaterialComponentId, MaterialComponentDescriptor>
    val entries: List<MaterialComponentDescriptor>

    init {
        val ordered = descriptors.sortedWith(
            compareBy<MaterialComponentDescriptor> { it.category.ordinal }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
                .thenBy { it.id.value },
        )
        val index = LinkedHashMap<MaterialComponentId, MaterialComponentDescriptor>(ordered.size)
        ordered.forEach { descriptor ->
            require(index.putIfAbsent(descriptor.id, descriptor) == null) {
                "Duplicate Material component id '" + descriptor.id + "'"
            }
        }
        byId = Collections.unmodifiableMap(index)
        entries = Collections.unmodifiableList(ordered)
    }

    val size: Int get() = entries.size

    fun find(id: MaterialComponentId): MaterialComponentDescriptor? = byId[id]

    fun inCategory(category: MaterialComponentCategory): List<MaterialComponentDescriptor> =
        entries.filter { it.category == category }

    fun withStatus(status: CatalogEntryStatus): List<MaterialComponentDescriptor> =
        entries.filter { it.status == status }

    fun search(query: String): List<MaterialComponentDescriptor> {
        require(query.isNotBlank()) { "Material component search query cannot be blank" }
        return entries.filter { it.matches(query) }
    }

    companion object {
        fun create(descriptors: Collection<MaterialComponentDescriptor>): MaterialComponentCatalog =
            MaterialComponentCatalog(descriptors)

        /**
         * Creates the project catalog for the dependency baseline supplied by Gradle.
         * Wear Material 3 is intentionally excluded from this Android phone/tablet/desktop catalog.
         */
        fun standard(version: MaterialComponentVersion): MaterialComponentCatalog {
            fun entry(
                id: String,
                category: MaterialComponentCategory,
                name: String,
                vararg apiNames: String,
                artifact: MaterialComponentArtifact = MaterialComponentArtifact.MATERIAL3,
                stability: MaterialApiStability = MaterialApiStability.STABLE,
                status: CatalogEntryStatus = CatalogEntryStatus.IMPLEMENTED,
                validation: CatalogValidationStatus = CatalogValidationStatus.NOT_COVERED,
                notes: String? = null,
                docs: String = "https://developer.android.com/develop/ui/compose/components",
            ) = MaterialComponentDescriptor(
                id = MaterialComponentId(id),
                category = category,
                displayName = name,
                artifact = artifact,
                apiNames = apiNames.toList(),
                version = version,
                stability = stability,
                status = status,
                validation = validation,
                documentationUrl = docs,
                notes = notes,
            )

            return create(
                listOf(
                    entry("material3.button", MaterialComponentCategory.ACTIONS, "Buttons",
                        "Button", "ElevatedButton", "FilledTonalButton", "OutlinedButton", "TextButton"),
                    entry("material3.icon-button", MaterialComponentCategory.ACTIONS, "Icon buttons",
                        "IconButton", "FilledIconButton", "FilledTonalIconButton", "OutlinedIconButton", "IconToggleButton"),
                    entry("material3.floating-action-button", MaterialComponentCategory.ACTIONS, "Floating action buttons",
                        "SmallFloatingActionButton", "FloatingActionButton", "LargeFloatingActionButton", "ExtendedFloatingActionButton"),
                    entry("material3.segmented-button", MaterialComponentCategory.ACTIONS, "Segmented buttons",
                        "SingleChoiceSegmentedButtonRow", "MultiChoiceSegmentedButtonRow", "SegmentedButton"),
                    entry("material3.badge", MaterialComponentCategory.COMMUNICATION, "Badges",
                        "Badge", "BadgedBox"),
                    entry("material3.progress-indicator", MaterialComponentCategory.COMMUNICATION, "Progress indicators",
                        "LinearProgressIndicator", "CircularProgressIndicator"),
                    entry("material3.snackbar", MaterialComponentCategory.COMMUNICATION, "Snackbar",
                        "Snackbar", "SnackbarHost", "SnackbarHostState"),
                    entry("material3.tooltip", MaterialComponentCategory.COMMUNICATION, "Tooltips",
                        "TooltipBox", "PlainTooltip", "RichTooltip"),
                    entry("material3.card", MaterialComponentCategory.CONTAINMENT, "Cards",
                        "Card", "ElevatedCard", "OutlinedCard"),
                    entry("material3.list-item", MaterialComponentCategory.CONTAINMENT, "List items", "ListItem"),
                    entry("material3.carousel", MaterialComponentCategory.CONTAINMENT, "Carousel",
                        "HorizontalMultiBrowseCarousel", "HorizontalUncontainedCarousel",
                        stability = MaterialApiStability.VERSION_GATED,
                        notes = "Verify availability against the pinned Material 3 artifact before use."),
                    entry("material3.dialog", MaterialComponentCategory.CONTAINMENT, "Dialogs",
                        "AlertDialog", "BasicAlertDialog"),
                    entry("material3.bottom-sheet", MaterialComponentCategory.CONTAINMENT, "Bottom sheets",
                        "ModalBottomSheet", "BottomSheetScaffold"),
                    entry("material3.divider", MaterialComponentCategory.CONTAINMENT, "Dividers",
                        "HorizontalDivider", "VerticalDivider"),
                    entry("material3.surface", MaterialComponentCategory.CONTAINMENT, "Surface", "Surface"),
                    entry("material3.scaffold", MaterialComponentCategory.CONTAINMENT, "Scaffold", "Scaffold"),
                    entry("material3.app-bar", MaterialComponentCategory.NAVIGATION, "App bars",
                        "TopAppBar", "CenterAlignedTopAppBar", "MediumTopAppBar", "LargeTopAppBar", "BottomAppBar"),
                    entry("material3.navigation-bar", MaterialComponentCategory.NAVIGATION, "Navigation bar",
                        "NavigationBar", "NavigationBarItem"),
                    entry("material3.navigation-drawer", MaterialComponentCategory.NAVIGATION, "Navigation drawer",
                        "ModalNavigationDrawer", "DismissibleNavigationDrawer", "PermanentNavigationDrawer",
                        "ModalDrawerSheet", "NavigationDrawerItem"),
                    entry("material3.navigation-rail", MaterialComponentCategory.NAVIGATION, "Navigation rail",
                        "NavigationRail", "NavigationRailItem"),
                    entry("material3.tabs", MaterialComponentCategory.NAVIGATION, "Tabs",
                        "PrimaryTabRow", "SecondaryTabRow", "ScrollableTabRow", "Tab"),
                    entry("material3.adaptive-layout", MaterialComponentCategory.LAYOUT, "Adaptive layouts",
                        "ThreePaneScaffold", "SupportingPaneScaffold", "ListDetailPaneScaffold",
                        artifact = MaterialComponentArtifact.MATERIAL3_ADAPTIVE,
                        stability = MaterialApiStability.VERSION_GATED,
                        notes = "Requires the separately versioned androidx.compose.material3.adaptive:adaptive artifact."),
                    entry("material3.adaptive-navigation", MaterialComponentCategory.NAVIGATION, "Adaptive navigation",
                        "NavigationSuiteScaffold", artifact = MaterialComponentArtifact.MATERIAL3_ADAPTIVE_NAVIGATION_SUITE,
                        stability = MaterialApiStability.VERSION_GATED,
                        status = if (version.material3AdaptiveNavigationSuite == null) {
                            CatalogEntryStatus.PLANNED
                        } else {
                            CatalogEntryStatus.IMPLEMENTED
                        },
                        validation = if (version.material3AdaptiveNavigationSuite == null) {
                            CatalogValidationStatus.NOT_COVERED
                        } else {
                            CatalogValidationStatus.TEST_SOURCE_PRESENT
                        },
                        notes = "Rendered by ActionAdaptiveNavigationSuite; requires the separately versioned androidx.compose.material3:material3-adaptive-navigation-suite artifact."),
                    entry("material3.checkbox", MaterialComponentCategory.SELECTION, "Checkboxes",
                        "Checkbox", "TriStateCheckbox"),
                    entry("material3.radio-button", MaterialComponentCategory.SELECTION, "Radio buttons", "RadioButton"),
                    entry("material3.switch", MaterialComponentCategory.SELECTION, "Switches", "Switch"),
                    entry("material3.slider", MaterialComponentCategory.SELECTION, "Sliders", "Slider", "RangeSlider"),
                    entry("material3.chip", MaterialComponentCategory.SELECTION, "Chips",
                        "AssistChip", "FilterChip", "InputChip", "SuggestionChip"),
                    entry("material3.date-picker", MaterialComponentCategory.SELECTION, "Date pickers",
                        "DatePicker", "DatePickerDialog", "DateRangePicker",
                        stability = MaterialApiStability.VERSION_GATED),
                    entry("material3.time-picker", MaterialComponentCategory.SELECTION, "Time pickers",
                        "TimePicker", "TimeInput", stability = MaterialApiStability.VERSION_GATED),
                    entry("material3.dropdown-menu", MaterialComponentCategory.SELECTION, "Dropdown menus",
                        "DropdownMenu", "DropdownMenuItem", "ExposedDropdownMenuBox"),
                    entry("material3.text-field", MaterialComponentCategory.TEXT_INPUTS, "Text fields",
                        "TextField", "OutlinedTextField"),
                    entry("material3.search", MaterialComponentCategory.TEXT_INPUTS, "Search",
                        "SearchBar", "DockedSearchBar", stability = MaterialApiStability.VERSION_GATED),
                    entry("compose.foundation.lazy", MaterialComponentCategory.LAYOUT, "Lazy layouts",
                        "LazyColumn", "LazyRow", "LazyVerticalGrid", "LazyHorizontalGrid",
                        artifact = MaterialComponentArtifact.FOUNDATION),
                    entry("compose.ui.insets", MaterialComponentCategory.LAYOUT, "Window insets",
                        "WindowInsets", "WindowInsetsSides", "windowInsetsPadding",
                        artifact = MaterialComponentArtifact.COMPOSE_UI),
                    entry("compose.foundation.focus", MaterialComponentCategory.INTERACTION, "Focus and keyboard input",
                        "focusable", "focusGroup", "onPreviewKeyEvent", "onKeyEvent",
                        artifact = MaterialComponentArtifact.FOUNDATION),
                ),
            )
        }
    }
}

private fun immutableStrings(values: Collection<String>): List<String> {
    val normalized = values.map(String::trim)
    require(normalized.none(String::isEmpty)) { "Material component API names cannot be blank" }
    return Collections.unmodifiableList(normalized.distinct())
}
