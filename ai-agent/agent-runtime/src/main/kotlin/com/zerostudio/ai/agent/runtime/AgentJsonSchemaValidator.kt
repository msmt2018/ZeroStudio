package com.zerostudio.ai.agent.runtime

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.math.BigDecimal
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.util.UUID
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

class AgentJsonSchemaException(
    val code: String,
    message: String,
) : IllegalArgumentException(message)

/**
 * Bounded JSON Schema validator for Agent tool arguments.
 *
 * Supports local JSON Pointer references, object/array/string/numeric constraints, applicators,
 * dependencies and common assertion formats. Remote references are deliberately rejected:
 * validating a tool schema must never perform network access.
 */
class AgentJsonSchemaValidator(
    private val maxSchemaBytes: Int = 1_048_576,
    private val maxInstanceBytes: Int = 1_048_576,
    private val maxDepth: Int = 64,
    private val maxNodes: Int = 20_000,
    private val maxErrors: Int = 100,
) {
    init {
        require(maxSchemaBytes > 0)
        require(maxInstanceBytes > 0)
        require(maxDepth in 1..256)
        require(maxNodes in 1..1_000_000)
        require(maxErrors in 1..10_000)
    }

    fun validate(instance: JsonElement, schema: JsonObject): List<String> {
        if (schema.toString().toByteArray(Charsets.UTF_8).size > maxSchemaBytes) {
            throw AgentJsonSchemaException("INVALID_TOOL_SCHEMA", "Tool schema exceeds the validation size limit")
        }
        if (instance.toString().toByteArray(Charsets.UTF_8).size > maxInstanceBytes) {
            throw AgentJsonSchemaException("INVALID_TOOL_ARGUMENTS", "Tool arguments exceed the validation size limit")
        }
        val budget = Budget(maxDepth, maxNodes)
        return validateNode(
            instance = instance,
            schemaElement = schema,
            rootSchema = schema,
            path = "$",
            depth = 0,
            budget = budget,
            activeReferences = mutableSetOf(),
        ).take(maxErrors)
    }

    private fun validateNode(
        instance: JsonElement,
        schemaElement: JsonElement,
        rootSchema: JsonObject,
        path: String,
        depth: Int,
        budget: Budget,
        activeReferences: MutableSet<String>,
    ): List<String> {
        budget.visit(depth)
        if (schemaElement is JsonPrimitive && schemaElement.booleanOrNull != null) {
            return if (schemaElement.booleanOrNull == true) emptyList()
            else listOf(path + ": rejected by false schema")
        }
        val schema = schemaElement as? JsonObject
            ?: invalidSchema("Schema at " + path + " must be an object or boolean")
        rejectUnsupportedKeywords(schema, path)

        val errors = mutableListOf<String>()
        val reference = stringKeyword(schema, "\$ref", path)
        if (reference != null) {
            val referenceKey = reference + "@" + path
            if (!activeReferences.add(referenceKey)) {
                invalidSchema("Circular reference at " + path + " cannot be resolved safely")
            }
            try {
                val target = resolveReference(reference, rootSchema)
                errors += validateNode(instance = instance, schemaElement = target,
                    rootSchema = rootSchema, path = path, depth = depth + 1,
                    budget = budget, activeReferences = activeReferences)
            } finally {
                activeReferences.remove(referenceKey)
            }
        }

        val declaredTypes = typeKeyword(schema, path)
        if (declaredTypes != null && declaredTypes.none { matchesType(instance, it) }) {
            errors += path + ": expected type " + declaredTypes.joinToString("|")
            return errors
        }

        schema["const"]?.let { expected ->
            if (instance != expected) errors += path + ": value does not match const"
        }
        schema["enum"]?.let { enumElement ->
            val values = enumElement as? JsonArray
                ?: invalidSchema("enum at " + path + " must be an array")
            if (values.none { it == instance }) errors += path + ": value is not in enum"
        }

        schema["allOf"]?.let { branches ->
            schemaArray(branches, "allOf", path).forEachIndexed { index, branch ->
                errors += validateNode(instance, branch, rootSchema, path, depth + 1, budget, activeReferences)
                    .map { "allOf[" + index + "]: " + it }
            }
        }
        schema["anyOf"]?.let { branches ->
            val results = schemaArray(branches, "anyOf", path).map { branch ->
                validateNode(instance, branch, rootSchema, path, depth + 1, budget, activeReferences)
            }
            if (results.none { it.isEmpty() }) errors += path + ": value does not match any anyOf branch"
        }
        schema["oneOf"]?.let { branches ->
            val results = schemaArray(branches, "oneOf", path).map { branch ->
                validateNode(instance, branch, rootSchema, path, depth + 1, budget, activeReferences)
            }
            if (results.count { it.isEmpty() } != 1) errors += path + ": value must match exactly one oneOf branch"
        }
        schema["not"]?.let { branch ->
            if (validateNode(instance, branch, rootSchema, path, depth + 1, budget, activeReferences).isEmpty()) {
                errors += path + ": value matches a forbidden not schema"
            }
        }
        val condition = schema["if"]
        if (condition != null) {
            val conditionMatches = validateNode(instance, condition, rootSchema, path, depth + 1, budget, activeReferences).isEmpty()
            val selected = if (conditionMatches) schema["then"] else schema["else"]
            if (selected != null) {
                errors += validateNode(instance, selected, rootSchema, path, depth + 1, budget, activeReferences)
            }
        }

        when (instance) {
            is JsonObject -> validateObject(instance, schema, rootSchema, path, depth, budget, activeReferences, errors)
            is JsonArray -> validateArray(instance, schema, rootSchema, path, depth, budget, activeReferences, errors)
            is JsonPrimitive -> {
                if (instance.isString) validateString(instance.content, schema, path, errors)
                else numberValue(instance)?.let { validateNumber(it, schema, path, errors) }
            }
            JsonNull -> Unit
        }
        return errors.take(maxErrors)
    }

    private fun validateObject(
        instance: JsonObject,
        schema: JsonObject,
        rootSchema: JsonObject,
        path: String,
        depth: Int,
        budget: Budget,
        activeReferences: MutableSet<String>,
        errors: MutableList<String>,
    ) {
        checkCount(instance.size, schema, "minProperties", "maxProperties", path, errors)
        val required = schema["required"]?.let { schemaArray(it, "required", path) }.orEmpty()
        required.forEach { element ->
            val key = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: invalidSchema("required at " + path + " must contain strings")
            if (key !in instance) errors += path + ": missing required property " + key
        }

        val properties = schema["properties"]?.let { schemaObject(it, "properties", path) }.orEmpty()
        val patternProperties = schema["patternProperties"]?.let { schemaObject(it, "patternProperties", path) }.orEmpty()
        val additional = schema["additionalProperties"]
        instance.forEach { (key, value) ->
            var matched = false
            properties[key]?.let { propertySchema ->
                matched = true
                errors += validateNode(value, propertySchema, rootSchema, childPath(path, key),
                    depth + 1, budget, activeReferences)
            }
            patternProperties.forEach { (pattern, propertySchema) ->
                if (compilePattern(pattern, path).matcher(key).find()) {
                    matched = true
                    errors += validateNode(value, propertySchema, rootSchema, childPath(path, key),
                        depth + 1, budget, activeReferences)
                }
            }
            if (!matched && additional != null) {
                when (additional) {
                    is JsonPrimitive -> {
                        if (additional.booleanOrNull == false) errors += childPath(path, key) + ": additional property is not allowed"
                        else if (additional.booleanOrNull == null) invalidSchema("additionalProperties at " + path + " must be boolean or schema")
                    }
                    else -> errors += validateNode(value, additional, rootSchema, childPath(path, key),
                        depth + 1, budget, activeReferences)
                }
            }
        }

        schema["propertyNames"]?.let { propertySchema ->
            instance.keys.forEach { key ->
                errors += validateNode(JsonPrimitive(key), propertySchema, rootSchema,
                    childPath(path, key), depth + 1, budget, activeReferences)
            }
        }
        schema["dependentRequired"]?.let { dependencyElement ->
            val dependencies = schemaObject(dependencyElement, "dependentRequired", path)
            dependencies.forEach { (trigger, requiredElement) ->
                if (trigger in instance) {
                    schemaArray(requiredElement, "dependentRequired." + trigger, path).forEach { item ->
                        val requiredName = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                            ?: invalidSchema("dependentRequired entries must be strings")
                        if (requiredName !in instance) {
                            errors += path + ": property " + trigger + " requires property " + requiredName
                        }
                    }
                }
            }
        }
        schema["dependentSchemas"]?.let { dependencyElement ->
            val dependencies = schemaObject(dependencyElement, "dependentSchemas", path)
            dependencies.forEach { (trigger, dependentSchema) ->
                if (trigger in instance) {
                    errors += validateNode(instance, dependentSchema, rootSchema, path,
                        depth + 1, budget, activeReferences)
                }
            }
        }
    }

    private fun validateArray(
        instance: JsonArray,
        schema: JsonObject,
        rootSchema: JsonObject,
        path: String,
        depth: Int,
        budget: Budget,
        activeReferences: MutableSet<String>,
        errors: MutableList<String>,
    ) {
        checkCount(instance.size, schema, "minItems", "maxItems", path, errors)
        if (booleanKeyword(schema, "uniqueItems", path) == true && instance.distinct().size != instance.size) {
            errors += path + ": array items must be unique"
        }
        schema["prefixItems"]?.let { prefix ->
            schemaArray(prefix, "prefixItems", path).forEachIndexed { index, itemSchema ->
                if (index < instance.size) {
                    errors += validateNode(instance[index], itemSchema, rootSchema, path + "[" + index + "]",
                        depth + 1, budget, activeReferences)
                }
            }
        }
        schema["items"]?.let { itemSchema ->
            val start = (schema["prefixItems"] as? JsonArray)?.size ?: 0
            for (index in start until instance.size) {
                errors += validateNode(instance[index], itemSchema, rootSchema, path + "[" + index + "]",
                    depth + 1, budget, activeReferences)
            }
        }
        schema["contains"]?.let { containsSchema ->
            val matching = instance.indices.count { index ->
                validateNode(instance[index], containsSchema, rootSchema, path + "[" + index + "]",
                    depth + 1, budget, activeReferences).isEmpty()
            }
            val minContains = integerKeyword(schema, "minContains", path) ?: 1
            val maxContains = integerKeyword(schema, "maxContains", path)
            if (matching < minContains || (maxContains != null && matching > maxContains)) {
                errors += path + ": contains matched " + matching + " items outside the allowed range"
            }
        }
    }

    private fun validateString(
        value: String,
        schema: JsonObject,
        path: String,
        errors: MutableList<String>,
    ) {
        val length = value.codePointCount(0, value.length)
        val minLength = integerKeyword(schema, "minLength", path)
        val maxLength = integerKeyword(schema, "maxLength", path)
        if (minLength != null && length < minLength) errors += path + ": string is shorter than minLength"
        if (maxLength != null && length > maxLength) errors += path + ": string is longer than maxLength"
        stringKeyword(schema, "pattern", path)?.let { pattern ->
            if (!compilePattern(pattern, path).matcher(value).find()) errors += path + ": string does not match pattern"
        }
        stringKeyword(schema, "format", path)?.let { format ->
            if (!matchesFormat(value, format)) errors += path + ": string does not satisfy format " + format
        }
    }

    private fun validateNumber(
        value: BigDecimal,
        schema: JsonObject,
        path: String,
        errors: MutableList<String>,
    ) {
        numberKeyword(schema, "minimum", path)?.let {
            if (value < it) errors += path + ": number is below minimum"
        }
        numberKeyword(schema, "maximum", path)?.let {
            if (value > it) errors += path + ": number is above maximum"
        }
        val exclusiveMinimum = schema["exclusiveMinimum"]
        val exclusiveMinimumBoolean = (exclusiveMinimum as? JsonPrimitive)?.booleanOrNull
        if (exclusiveMinimum is JsonPrimitive && !exclusiveMinimum.isString && exclusiveMinimumBoolean == null && exclusiveMinimum.content.toBigDecimalOrNull() != null) {
            if (value <= exclusiveMinimum.content.toBigDecimal()) errors += path + ": number is not above exclusiveMinimum"
        } else if (exclusiveMinimumBoolean == true) {
            numberKeyword(schema, "minimum", path)?.let {
                if (value <= it) errors += path + ": number is not above exclusive minimum"
            }
        } else if (exclusiveMinimum != null && exclusiveMinimumBoolean == null) {
            invalidSchema("exclusiveMinimum at " + path + " must be a number or boolean")
        }
        val exclusiveMaximum = schema["exclusiveMaximum"]
        val exclusiveMaximumBoolean = (exclusiveMaximum as? JsonPrimitive)?.booleanOrNull
        if (exclusiveMaximum is JsonPrimitive && !exclusiveMaximum.isString && exclusiveMaximumBoolean == null && exclusiveMaximum.content.toBigDecimalOrNull() != null) {
            if (value >= exclusiveMaximum.content.toBigDecimal()) errors += path + ": number is not below exclusiveMaximum"
        } else if (exclusiveMaximumBoolean == true) {
            numberKeyword(schema, "maximum", path)?.let {
                if (value >= it) errors += path + ": number is not below exclusive maximum"
            }
        } else if (exclusiveMaximum != null && exclusiveMaximumBoolean == null) {
            invalidSchema("exclusiveMaximum at " + path + " must be a number or boolean")
        }
        numberKeyword(schema, "multipleOf", path)?.let { divisor ->
            if (divisor <= BigDecimal.ZERO) invalidSchema("multipleOf at " + path + " must be positive")
            if (value.remainder(divisor).compareTo(BigDecimal.ZERO) != 0) {
                errors += path + ": number is not a multipleOf constraint"
            }
        }
    }

    private fun resolveReference(reference: String, root: JsonObject): JsonElement {
        if (reference == "#") return root
        if (!reference.startsWith("#/")) {
            invalidSchema("Only local JSON Pointer references are supported: " + reference)
        }
        var current: JsonElement = root
        reference.removePrefix("#/").split("/").forEach { rawSegment ->
            val segment = rawSegment.replace("~1", "/").replace("~0", "~")
            current = when (val parent = current) {
                is JsonObject -> parent[segment]
                is JsonArray -> segment.toIntOrNull()?.let(parent::getOrNull)
                else -> null
            } ?: invalidSchema("Unresolved local JSON Pointer reference: " + reference)
        }
        return current
    }

    private fun rejectUnsupportedKeywords(schema: JsonObject, path: String) {
        val unsupported = setOf(
            "\$dynamicRef", "\$dynamicAnchor", "unevaluatedItems", "unevaluatedProperties",
            "contentSchema", "contentEncoding", "contentMediaType",
        )
        val found = unsupported.firstOrNull { it in schema }
        if (found != null) invalidSchema("Unsupported JSON Schema keyword " + found + " at " + path)
    }

    private fun typeKeyword(schema: JsonObject, path: String): Set<String>? {
        val element = schema["type"] ?: return null
        val supported = setOf("null", "boolean", "object", "array", "number", "integer", "string")
        val values = when (element) {
            is JsonPrimitive -> listOf(element)
            is JsonArray -> element.map {
                it as? JsonPrimitive ?: invalidSchema("type at " + path + " must contain strings")
            }
            else -> invalidSchema("type at " + path + " must be a string or array")
        }
        val types = values.map { primitive ->
            if (!primitive.isString || primitive.content !in supported) {
                invalidSchema("Unsupported JSON Schema type at " + path)
            }
            primitive.content
        }.toSet()
        if (types.isEmpty()) invalidSchema("type at " + path + " must not be empty")
        return types
    }

    private fun matchesType(value: JsonElement, type: String): Boolean = when (type) {
        "null" -> value === JsonNull
        "boolean" -> value is JsonPrimitive && value.booleanOrNull != null
        "object" -> value is JsonObject
        "array" -> value is JsonArray
        "number" -> numberValue(value) != null
        "integer" -> numberValue(value)?.stripTrailingZeros()?.scale()?.let { it <= 0 } == true
        "string" -> value is JsonPrimitive && value.isString
        else -> false
    }

    private fun matchesFormat(value: String, format: String): Boolean = when (format) {
        "date" -> runCatching { LocalDate.parse(value) }.isSuccess
        "time" -> runCatching { OffsetTime.parse(value) }.isSuccess || runCatching { LocalTime.parse(value) }.isSuccess
        "date-time" -> runCatching { OffsetDateTime.parse(value) }.isSuccess || runCatching { Instant.parse(value) }.isSuccess
        "uri" -> runCatching { URI(value).isAbsolute }.getOrDefault(false)
        "uri-reference" -> runCatching { URI(value) }.isSuccess
        "uuid" -> runCatching { UUID.fromString(value) }.isSuccess
        "email" -> EMAIL_PATTERN.matcher(value).matches()
        "ipv4" -> value.split(".").size == 4 && value.split(".").all {
            it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) && (it.toIntOrNull()?.let { octet -> octet in 0..255 } == true)
        }
        "hostname" -> value.length <= 253 && HOSTNAME_PATTERN.matcher(value).matches()
        "regex" -> runCatching { Pattern.compile(value) }.isSuccess
        else -> true
    }

    private fun checkCount(
        count: Int,
        schema: JsonObject,
        minimumName: String,
        maximumName: String,
        path: String,
        errors: MutableList<String>,
    ) {
        val minimum = integerKeyword(schema, minimumName, path)
        val maximum = integerKeyword(schema, maximumName, path)
        if (minimum != null && count < minimum) errors += path + ": count is below " + minimumName
        if (maximum != null && count > maximum) errors += path + ": count is above " + maximumName
    }

    private fun integerKeyword(schema: JsonObject, name: String, path: String): Int? {
        val value = numberKeyword(schema, name, path) ?: return null
        val integer = runCatching { value.intValueExact() }.getOrNull()
            ?: invalidSchema(name + " at " + path + " must be an integer")
        if (integer < 0) invalidSchema(name + " at " + path + " must not be negative")
        return integer
    }

    private fun numberKeyword(schema: JsonObject, name: String, path: String): BigDecimal? {
        val element = schema[name] ?: return null
        val primitive = element as? JsonPrimitive
            ?: invalidSchema(name + " at " + path + " must be a number")
        if (primitive.isString || primitive.booleanOrNull != null) {
            invalidSchema(name + " at " + path + " must be a number")
        }
        return primitive.content.toBigDecimalOrNull()
            ?: invalidSchema(name + " at " + path + " must be a finite JSON number")
    }

    private fun stringKeyword(schema: JsonObject, name: String, path: String): String? {
        val element = schema[name] ?: return null
        val primitive = element as? JsonPrimitive
            ?: invalidSchema(name + " at " + path + " must be a string")
        if (!primitive.isString) invalidSchema(name + " at " + path + " must be a string")
        return primitive.content
    }

    private fun booleanKeyword(schema: JsonObject, name: String, path: String): Boolean? {
        val element = schema[name] ?: return null
        val primitive = element as? JsonPrimitive
            ?: invalidSchema(name + " at " + path + " must be a boolean")
        return primitive.booleanOrNull ?: invalidSchema(name + " at " + path + " must be a boolean")
    }

    private fun schemaArray(element: JsonElement, name: String, path: String): JsonArray =
        element as? JsonArray ?: invalidSchema(name + " at " + path + " must be an array")

    private fun schemaObject(element: JsonElement, name: String, path: String): JsonObject =
        element as? JsonObject ?: invalidSchema(name + " at " + path + " must be an object")

    private fun compilePattern(pattern: String, path: String): Pattern {
        if (pattern.length > 2_048) invalidSchema("pattern at " + path + " exceeds the length limit")
        return try {
            Pattern.compile(pattern)
        } catch (failure: PatternSyntaxException) {
            invalidSchema("Invalid regular expression at " + path + ": " + failure.description)
        }
    }

    private fun numberValue(element: JsonElement): BigDecimal? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString || primitive.booleanOrNull != null) return null
        return primitive.content.toBigDecimalOrNull()
    }

    private fun childPath(parent: String, child: String): String =
        parent + "['" + child.replace("'", "\\'") + "']"

    private fun invalidSchema(message: String): Nothing =
        throw AgentJsonSchemaException("INVALID_TOOL_SCHEMA", message)

    private class Budget(
        private val maxDepth: Int,
        private val maxNodes: Int,
    ) {
        private var nodes = 0

        fun visit(depth: Int) {
            if (depth > maxDepth) {
                throw AgentJsonSchemaException("INVALID_TOOL_SCHEMA", "Schema/instance nesting exceeds the maximum depth")
            }
            nodes++
            if (nodes > maxNodes) {
                throw AgentJsonSchemaException("INVALID_TOOL_ARGUMENTS", "Tool arguments exceed the validation complexity limit")
            }
        }
    }

    private companion object {
        val EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
        val HOSTNAME_PATTERN = Pattern.compile("(?i)^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$")
    }
}
