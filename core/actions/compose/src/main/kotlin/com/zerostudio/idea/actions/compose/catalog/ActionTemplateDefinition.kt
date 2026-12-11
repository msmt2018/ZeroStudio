package com.zerostudio.idea.actions.compose.catalog

import com.zerostudio.idea.actions.core.model.ActionSurface
import java.util.Collections
import java.util.Locale

@JvmInline
value class ActionTemplateId(val value: String) {
    init {
        require(ID_PATTERN.matches(value)) { "Invalid ActionTemplateId: '$value'" }
    }
    override fun toString(): String = value
    private companion object {
        val ID_PATTERN = Regex("""(?:menu|view)\.[a-z][A-Za-z0-9]*(?:[.-][A-Za-z0-9]+)*""")
    }
}

enum class ActionTemplateCategory { MENU, NAVIGATION, PANEL, FORM, STATE, COMMAND }
enum class ActionTemplateStatus { PLANNED, IMPLEMENTED, DEPRECATED }
enum class ActionTemplateValidation { NOT_COVERED, TEST_SOURCE_PRESENT, CI_VERIFIED }
enum class ActionTemplateParameterType {
    STRING, BOOLEAN, INTEGER, DECIMAL, ENUM, ACTION_GROUP_ID, DESTINATION_ID, SEARCH_QUERY,
}
enum class ActionTemplatePreset {
    MATERIAL_STANDARD, COMPACT_IDE, COMFORTABLE_TOUCH, DENSE_DESKTOP, HIGH_CONTRAST, REDUCED_MOTION,
}
enum class ActionTemplateFallback {
    EMPTY, LOADING, ERROR, PERMISSION_DENIED, OFFLINE, READ_ONLY, PARTIAL_SUCCESS, CONTENT_OVERFLOW,
}

class ActionTemplateParameterDescriptor(
    val name: String,
    val type: ActionTemplateParameterType,
    val required: Boolean = false,
    allowedValues: Collection<String> = emptyList(),
    val minimum: Double? = null,
    val maximum: Double? = null,
    val maxLength: Int? = null,
) {
    val allowedValues: Set<String> = immutableStrings(allowedValues)

    init {
        require(PARAMETER_NAME_PATTERN.matches(name)) { "Invalid template parameter name: '$name'" }
        require(this.allowedValues.none(String::isBlank)) { "Template parameter '$name' contains a blank allowed value" }
        require(type == ActionTemplateParameterType.ENUM || this.allowedValues.isEmpty()) {
            "Only ENUM parameters may declare allowedValues"
        }
        require(type != ActionTemplateParameterType.ENUM || this.allowedValues.isNotEmpty()) {
            "ENUM parameter '$name' must declare at least one allowed value"
        }
        require(minimum == null || minimum.isFinite()) { "Template parameter '$name' minimum must be finite" }
        require(maximum == null || maximum.isFinite()) { "Template parameter '$name' maximum must be finite" }
        require(minimum == null || maximum == null || minimum <= maximum) {
            "Template parameter '$name' has an inverted numeric range"
        }
        require(type != ActionTemplateParameterType.INTEGER || minimum == null || minimum % 1.0 == 0.0) {
            "Integer template parameter '$name' must use an integral minimum"
        }
        require(type != ActionTemplateParameterType.INTEGER || maximum == null || maximum % 1.0 == 0.0) {
            "Integer template parameter '$name' must use an integral maximum"
        }
        require(minimum == null || type == ActionTemplateParameterType.INTEGER ||
            type == ActionTemplateParameterType.DECIMAL) { "Only numeric parameters may declare a minimum" }
        require(maximum == null || type == ActionTemplateParameterType.INTEGER ||
            type == ActionTemplateParameterType.DECIMAL) { "Only numeric parameters may declare a maximum" }
        require(maxLength == null || maxLength > 0) { "Template parameter '$name' maxLength must be positive" }
        require(maxLength == null || type == ActionTemplateParameterType.STRING ||
            type == ActionTemplateParameterType.SEARCH_QUERY) {
            "Only string and search-query parameters may declare maxLength"
        }
    }

    private companion object {
        val PARAMETER_NAME_PATTERN = Regex("[a-z][A-Za-z0-9]*")
    }
}

class ActionTemplateSlotDescriptor(
    val name: String,
    val required: Boolean = false,
    val repeatable: Boolean = false,
    val maximumInstances: Int? = if (repeatable) null else 1,
) {
    init {
        require(SLOT_NAME_PATTERN.matches(name)) { "Invalid template slot name: '$name'" }
        require(maximumInstances == null || maximumInstances > 0) {
            "Template slot '$name' maximumInstances must be positive or unbounded"
        }
        require(repeatable || maximumInstances == 1) {
            "Non-repeatable template slot '$name' must have exactly one instance"
        }
    }
    private companion object {
        val SLOT_NAME_PATTERN = Regex("[a-z][A-Za-z0-9]*")
    }
}

/**
 * Immutable renderer-level contract for a reusable Action template.
 *
 * A definition contains metadata and typed requirements only. It never stores Composable lambdas,
 * callbacks, handlers, state holders, Android objects, or lifecycle owners. Template implementations
 * resolve these contracts inside the Compose module and delegate all Action execution to the host.
 */
class ActionTemplateDefinition(
    val id: ActionTemplateId,
    val category: ActionTemplateCategory,
    val displayName: String,
    val description: String,
    val apiVersion: SemanticVersion,
    val status: ActionTemplateStatus,
    val validation: ActionTemplateValidation,
    sourcePaths: Collection<String> = emptyList(),
    testPaths: Collection<String> = emptyList(),
    actionComponentDependencies: Collection<ActionComponentId> = emptySet(),
    materialComponentDependencies: Collection<MaterialComponentId> = emptySet(),
    surfaces: Collection<ActionSurface> = emptySet(),
    slots: Collection<ActionTemplateSlotDescriptor> = emptyList(),
    parameters: Collection<ActionTemplateParameterDescriptor> = emptyList(),
    presets: Collection<ActionTemplatePreset> = emptySet(),
    fallbacks: Collection<ActionTemplateFallback> = emptySet(),
    keywords: Collection<String> = emptyList(),
) {
    val sourcePaths: List<String> = immutablePaths(sourcePaths, "source")
    val testPaths: List<String> = immutablePaths(testPaths, "test")
    val actionComponentDependencies: Set<ActionComponentId> =
        Collections.unmodifiableSet(actionComponentDependencies.toSortedSet(compareBy { it.value }))
    val materialComponentDependencies: Set<MaterialComponentId> =
        Collections.unmodifiableSet(materialComponentDependencies.toSortedSet(compareBy { it.value }))
    val surfaces: Set<ActionSurface> =
        Collections.unmodifiableSet(surfaces.toSortedSet(compareBy { it.ordinal }))
    val slots: List<ActionTemplateSlotDescriptor> = Collections.unmodifiableList(slots.toList())
    val parameters: List<ActionTemplateParameterDescriptor> = Collections.unmodifiableList(parameters.toList())
    val presets: Set<ActionTemplatePreset> =
        Collections.unmodifiableSet(presets.toSortedSet(compareBy { it.ordinal }))
    val fallbacks: Set<ActionTemplateFallback> =
        Collections.unmodifiableSet(fallbacks.toSortedSet(compareBy { it.ordinal }))
    val keywords: Set<String> = immutableStrings(keywords)

    init {
        require(displayName.isNotBlank()) { "Template '$id' displayName cannot be blank" }
        require(description.isNotBlank()) { "Template '$id' description cannot be blank" }
        require(this.sourcePaths.distinct().size == this.sourcePaths.size) {
            "Template '$id' contains duplicate source paths"
        }
        require(this.testPaths.distinct().size == this.testPaths.size) {
            "Template '$id' contains duplicate test paths"
        }
        require(this.slots.map(ActionTemplateSlotDescriptor::name).distinct().size == this.slots.size) {
            "Template '$id' contains duplicate slot names"
        }
        require(this.parameters.map(ActionTemplateParameterDescriptor::name).distinct().size == this.parameters.size) {
            "Template '$id' contains duplicate parameter names"
        }
        require(this.presets.isNotEmpty()) { "Template '$id' must support at least one preset" }
        require(category !in setOf(ActionTemplateCategory.MENU, ActionTemplateCategory.NAVIGATION, ActionTemplateCategory.COMMAND) ||
            this.surfaces.isNotEmpty()) { "Menu, navigation and command templates must declare their Action surfaces" }
        require(status != ActionTemplateStatus.IMPLEMENTED || this.sourcePaths.isNotEmpty()) {
            "Implemented template '$id' must declare at least one implementation source"
        }
        require(validation == ActionTemplateValidation.NOT_COVERED || this.testPaths.isNotEmpty()) {
            "Template '$id' declares test validation without test source paths"
        }
        require(validation != ActionTemplateValidation.CI_VERIFIED ||
            (status == ActionTemplateStatus.IMPLEMENTED && this.sourcePaths.isNotEmpty())) {
            "CI-verified template '$id' must be implemented and have source paths"
        }
    }

    internal fun matches(query: String): Boolean {
        val normalized = query.trim().lowercase(Locale.ROOT)
        return id.value.lowercase(Locale.ROOT).contains(normalized) ||
            displayName.lowercase(Locale.ROOT).contains(normalized) ||
            description.lowercase(Locale.ROOT).contains(normalized) ||
            keywords.any { it.lowercase(Locale.ROOT).contains(normalized) } ||
            actionComponentDependencies.any { it.value.lowercase(Locale.ROOT).contains(normalized) } ||
            materialComponentDependencies.any { it.value.lowercase(Locale.ROOT).contains(normalized) }
    }
}

private fun immutableStrings(values: Collection<String>): Set<String> {
    val normalized = values.map(String::trim)
    require(normalized.none(String::isEmpty)) { "Template metadata values cannot be blank" }
    require(normalized.distinct().size == normalized.size) { "Template metadata values cannot contain duplicates" }
    return Collections.unmodifiableSet(normalized.toSortedSet())
}

private fun immutablePaths(values: Collection<String>, kind: String): List<String> {
    val normalized = values.map(String::trim)
    require(normalized.none(String::isEmpty)) { "Template $kind paths cannot be blank" }
    normalized.forEach { path ->
        require(!path.startsWith('/') && '\\' !in path && path.split('/').none { it == ".." || it == "." }) {
            "Template $kind path must be a normalized relative path: '$path'"
        }
        val root = if (kind == "source") "src/main/kotlin/" else "src/androidTest/kotlin/"
        require(path.startsWith(root) && path.endsWith(".kt")) {
            "Template $kind path must be a Kotlin path under '$root'"
        }
    }
    return Collections.unmodifiableList(normalized)
}
