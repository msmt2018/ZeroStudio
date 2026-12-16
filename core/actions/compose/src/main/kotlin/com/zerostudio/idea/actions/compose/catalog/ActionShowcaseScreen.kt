package com.zerostudio.idea.actions.compose.catalog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The executable gallery sections required by the Material 3 Showcase specification. */
enum class ActionShowcaseSection(val title: String) {
    ACTIONS("Actions"),
    MENUS("Menus"),
    NAVIGATION("Navigation"),
    SELECTION("Selection"),
    INPUTS("Inputs"),
    COMMUNICATION("Communication"),
    CONTAINMENT("Containment"),
    TEMPLATES("Templates"),
    THEME("Theme"),
    INTERACTION("Interaction"),
}

/**
 * Standalone, runnable Compose showcase for Material metadata and Action templates.
 *
 * The screen is intentionally a harness rather than an application Activity: embed it in a sample
 * Activity, Preview host, or instrumentation test. Every preview owns only ephemeral demo state;
 * it does not register or execute production Actions.
 */
@Composable
fun ActionShowcaseScreen(
    materialCatalog: MaterialComponentCatalog,
    templateCatalog: ActionTemplateCatalog = ActionTemplateCatalog.standard(),
    modifier: Modifier = Modifier,
    title: String = "Component Showcase",
    initialSection: ActionShowcaseSection = ActionShowcaseSection.ACTIONS,
    onOpenDocumentation: ((String) -> Unit)? = null,
) {
    var section by remember(initialSection) { mutableStateOf(initialSection) }
    var query by remember { mutableStateOf("") }
    var selectedComponentId by remember { mutableStateOf<MaterialComponentId?>(null) }
    var darkPreview by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    val materialEntries = remember(materialCatalog, section, query) {
        materialCatalog.entries.filter { descriptor ->
            section.matches(descriptor) &&
                (query.isBlank() || descriptor.displayName.contains(query, ignoreCase = true) ||
                    descriptor.apiNames.any { it.contains(query, ignoreCase = true) })
        }
    }
    val templateEntries = remember(templateCatalog, query) {
        templateCatalog.entries.filter { definition ->
            query.isBlank() || definition.displayName.contains(query, ignoreCase = true) ||
                definition.id.value.contains(query, ignoreCase = true)
        }
    }
    val selected = materialEntries.firstOrNull { it.id == selectedComponentId }
        ?: materialEntries.firstOrNull()

    MaterialTheme(colorScheme = if (darkPreview) darkColorScheme() else lightColorScheme()) {
        Scaffold(modifier = modifier.fillMaxSize()) { insets ->
            Column(
                modifier = Modifier.fillMaxSize().padding(insets).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Live Material 3 and Action component catalog",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Dark")
                        Switch(checked = darkPreview, onCheckedChange = { darkPreview = it })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ActionShowcaseSection.entries.forEach { candidate ->
                        FilterChip(
                            selected = section == candidate,
                            onClick = {
                                section = candidate
                                selectedComponentId = null
                            },
                            label = { Text(candidate.title) },
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Search components and APIs") },
                )
                if (section == ActionShowcaseSection.TEMPLATES) {
                    Text(
                        "${templateEntries.size} templates · ${templateEntries.count { it.status == ActionTemplateStatus.IMPLEMENTED }} implemented",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(templateEntries, key = { it.id.value }) { entry ->
                            TemplateGalleryCard(entry)
                        }
                    }
                } else {
                    Text(
                        "${materialEntries.size} components",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        selected?.let { descriptor ->
                            item(key = "preview:${descriptor.id.value}") {
                                ShowcasePreview(
                                    section = section,
                                    descriptor = descriptor,
                                    onOpenDocumentation = { url ->
                                        if (onOpenDocumentation != null) onOpenDocumentation(url)
                                        else uriHandler.openUri(url)
                                    },
                                )
                            }
                        }
                        items(materialEntries, key = { it.id.value }) { descriptor ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    selectedComponentId = descriptor.id
                                },
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(descriptor.displayName, style = MaterialTheme.typography.titleMedium)
                                        Text(descriptor.status.name, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(descriptor.id.value, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        descriptor.apiNames.joinToString(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ActionShowcaseSection.matches(descriptor: MaterialComponentDescriptor): Boolean =
    when (this) {
        ActionShowcaseSection.ACTIONS -> descriptor.category == MaterialComponentCategory.ACTIONS
        ActionShowcaseSection.MENUS -> descriptor.id.value.contains("dropdown") ||
            descriptor.id.value.contains("menu") || descriptor.displayName.contains("menu", true)
        ActionShowcaseSection.NAVIGATION -> descriptor.category == MaterialComponentCategory.NAVIGATION
        ActionShowcaseSection.SELECTION -> descriptor.category == MaterialComponentCategory.SELECTION
        ActionShowcaseSection.INPUTS -> descriptor.category == MaterialComponentCategory.TEXT_INPUTS
        ActionShowcaseSection.COMMUNICATION -> descriptor.category == MaterialComponentCategory.COMMUNICATION
        ActionShowcaseSection.CONTAINMENT -> descriptor.category == MaterialComponentCategory.CONTAINMENT
        ActionShowcaseSection.TEMPLATES -> false
        ActionShowcaseSection.THEME -> descriptor.id.value.contains("surface") ||
            descriptor.id.value.contains("scaffold") || descriptor.id.value.contains("typography")
        ActionShowcaseSection.INTERACTION -> descriptor.category == MaterialComponentCategory.INTERACTION
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveNavigationSuiteApi::class)
@Composable
private fun ShowcasePreview(
    section: ActionShowcaseSection,
    descriptor: MaterialComponentDescriptor,
    onOpenDocumentation: (String) -> Unit,
) {
    var clicked by remember(descriptor.id) { mutableIntStateOf(0) }
    var checked by remember(descriptor.id) { mutableStateOf(true) }
    var selected by remember(descriptor.id) { mutableIntStateOf(0) }
    var slider by remember(descriptor.id) { mutableFloatStateOf(0.45f) }
    var input by remember(descriptor.id) { mutableStateOf("ZeroStudio") }
    var menuExpanded by remember(descriptor.id) { mutableStateOf(false) }
    var dialogVisible by remember(descriptor.id) { mutableStateOf(false) }
    var sheetVisible by remember(descriptor.id) { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Interactive preview", style = MaterialTheme.typography.titleLarge)
            Text(descriptor.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                descriptor.apiNames.joinToString(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (section) {
                ActionShowcaseSection.ACTIONS -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { clicked++ }) { Text("Button ($clicked)") }
                        OutlinedButton(onClick = { clicked++ }) { Text("Outlined") }
                        FilledTonalButton(onClick = { clicked++ }) { Text("Tonal") }
                    }
                    FloatingActionButton(onClick = { clicked++ }) { Text("+") }
                }
                ActionShowcaseSection.MENUS -> {
                    Box {
                        Button(onClick = { menuExpanded = true }) { Text("Open dropdown") }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            listOf("Open", "Duplicate", "Delete").forEach { label ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = { menuExpanded = false; clicked++ },
                                )
                            }
                        }
                    }
                    Text("Selected menu actions: $clicked")
                }
                ActionShowcaseSection.NAVIGATION -> {
                    NavigationSuiteScaffold(
                        navigationItems = {
                            listOf("Home", "Search", "Settings").forEachIndexed { index, label ->
                                NavigationSuiteItem(
                                    selected = selected == index,
                                    onClick = { selected = index },
                                    icon = { Text(label.take(1)) },
                                    label = { Text(label) },
                                )
                            }
                        },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(112.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Destination ${selected + 1}")
                        }
                    }
                }
                ActionShowcaseSection.SELECTION -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = { checked = it })
                        Text("Checkbox")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == 0, onClick = { selected = 0 })
                        Text("Option A")
                        RadioButton(selected = selected == 1, onClick = { selected = 1 })
                        Text("Option B")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = checked, onCheckedChange = { checked = it })
                        Text("Switch")
                    }
                    Slider(value = slider, onValueChange = { slider = it })
                    Text("Value: ${(slider * 100).toInt()}%")
                }
                ActionShowcaseSection.INPUTS -> {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Editable input") },
                        supportingText = { Text("${input.length} characters") },
                    )
                }
                ActionShowcaseSection.COMMUNICATION -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Badge { Text("3") }
                        Text("Unread notifications")
                    }
                    LinearProgressIndicator(progress = { slider }, modifier = Modifier.fillMaxWidth())
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Button(onClick = { scope.launch { snackbar.showSnackbar("Action feedback preview") } }) {
                        Text("Show snackbar")
                    }
                    SnackbarHost(hostState = snackbar)
                }
                ActionShowcaseSection.CONTAINMENT -> {
                    Card(Modifier.fillMaxWidth()) {
                        Text("Material Card", Modifier.padding(16.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { dialogVisible = true }) { Text("Dialog") }
                        OutlinedButton(onClick = { sheetVisible = true }) { Text("Bottom sheet") }
                    }
                    if (dialogVisible) {
                        AlertDialog(
                            onDismissRequest = { dialogVisible = false },
                            title = { Text("Preview dialog") },
                            text = { Text("This is an interactive Material 3 dialog preview.") },
                            confirmButton = {
                                TextButton(onClick = { dialogVisible = false }) { Text("Close") }
                            },
                        )
                    }
                    if (sheetVisible) {
                        ModalBottomSheet(onDismissRequest = { sheetVisible = false }) {
                            Text("Bottom sheet preview", Modifier.padding(24.dp))
                        }
                    }
                }
                ActionShowcaseSection.TEMPLATES -> Unit
                ActionShowcaseSection.THEME -> {
                    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Surface / typography")
                            Text("Headline", style = MaterialTheme.typography.headlineSmall)
                            Text("Body content", style = MaterialTheme.typography.bodyMedium)
                            Text("Label", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                ActionShowcaseSection.INTERACTION -> {
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { clicked++ }.focusable(),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Touch / mouse / keyboard focus target")
                            Text("Activated $clicked times")
                        }
                    }
                    Button(onClick = { clicked++ }) { Text("Keyboard-activatable button") }
                }
            }
            HorizontalDivider()
            Text(
                "Artifact: ${descriptor.artifact.coordinate} · API stability: ${descriptor.stability}",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { onOpenDocumentation(descriptor.documentationUrl) }) {
                Text("Open official API documentation")
            }
        }
    }
}


@Composable
private fun TemplateGalleryCard(definition: ActionTemplateDefinition) {
    var expanded by remember(definition.id) { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(definition.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(definition.id.value, style = MaterialTheme.typography.bodySmall)
                }
                Text(definition.status.name, style = MaterialTheme.typography.labelSmall)
            }
            Text(definition.description, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Hide preview" else "Preview template")
            }
            if (expanded) TemplateInteractivePreview(definition.id.value)
        }
    }
}

@Composable
private fun TemplateInteractivePreview(templateId: String) {
    var value by remember(templateId) { mutableStateOf("") }
    var enabled by remember(templateId) { mutableStateOf(true) }
    var progress by remember(templateId) { mutableFloatStateOf(0.35f) }
    var menuExpanded by remember(templateId) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            templateId.contains("settings") -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                    Text("Enable setting")
                }
                Slider(value = progress, onValueChange = { progress = it })
            }
            templateId.contains("inspector") || templateId.contains("form") ||
                templateId.contains("picker") -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Template input") },
                )
                Button(onClick = { enabled = !enabled }) { Text("Apply selection") }
                Text(if (enabled) "Selection applied" else "Selection not applied")
            }
            templateId.contains("command") || templateId.contains("context") ||
                templateId.contains("menu") -> {
                Box {
                    Button(onClick = { menuExpanded = true }) { Text("Open actions") }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        listOf("Run", "Configure", "Dismiss").forEach { action ->
                            DropdownMenuItem(
                                text = { Text(action) },
                                onClick = { menuExpanded = false; value = action },
                            )
                        }
                    }
                }
                Text(value.ifBlank { "Choose an action" })
            }
            templateId.contains("task") || templateId.contains("progress") -> {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Button(onClick = { progress = (progress + 0.2f).coerceAtMost(1f) }) {
                    Text("Advance task")
                }
            }
            else -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Preview value") },
                )
                Button(onClick = { value = "Updated" }) { Text("Run preview") }
            }
        }
    }
}
