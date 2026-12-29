package com.zerostudio.ai.model.registry

import com.zerostudio.ai.provider.api.ModelCapabilities
import com.zerostudio.ai.provider.api.ModelCapability
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ModelLimits
import com.zerostudio.ai.provider.api.ModelModality

/**
 * Matching rules are advisory metadata only. Provider-supplied metadata and explicit
 * user overrides always have higher precedence.
 */
data class ModelRule(
    val id: String,
    val priority: Int,
    val matcher: ModelMatcher,
    val kind: ModelKind?,
    val capabilities: ModelCapabilities?,
    val limits: ModelLimits?
) {
    init {
        require(id.isNotBlank())
    }
}

sealed interface ModelMatcher {
    fun score(modelId: String, tokens: List<String>): Int?

    data class Exact(val value: String) : ModelMatcher {
        override fun score(modelId: String, tokens: List<String>): Int? =
            if (modelId.equals(value, ignoreCase = true)) 10_000 + value.length else null
    }

    data class Sequence(val terms: List<Term>) : ModelMatcher {
        init {
            require(terms.isNotEmpty())
        }

        override fun score(modelId: String, tokens: List<String>): Int? {
            var cursor = 0
            for (term in terms) {
                var found = false
                while (cursor < tokens.size) {
                    if (term.matches(tokens[cursor++])) {
                        found = true
                        break
                    }
                }
                if (!found) return null
            }
            return terms.size * 100 + terms.sumOf { it.specificity }
        }
    }

    data class Excluding(
        val include: ModelMatcher,
        val exclude: ModelMatcher
    ) : ModelMatcher {
        override fun score(modelId: String, tokens: List<String>): Int? {
            if (exclude.score(modelId, tokens) != null) return null
            return include.score(modelId, tokens)
        }
    }
}

sealed interface Term {
    val specificity: Int
    fun matches(token: String): Boolean

    data class AnyOf(val values: Set<String>) : Term {
        init {
            require(values.isNotEmpty())
        }
        override val specificity: Int = 10
        override fun matches(token: String): Boolean = values.any { it.equals(token, true) }
    }

    data class Pattern(val expression: Regex) : Term {
        override val specificity: Int = 5
        override fun matches(token: String): Boolean = expression.matches(token)
    }
}

class ModelRuleBuilder internal constructor(private val id: String) {
    private var priority: Int = 0
    private var matcher: ModelMatcher? = null
    private var kind: ModelKind? = null
    private var capabilities: ModelCapabilities? = null
    private var limits: ModelLimits? = null

    fun priority(value: Int) { priority = value }
    fun exact(modelId: String) { matcher = ModelMatcher.Exact(modelId) }
    fun sequence(vararg terms: String) {
        matcher = ModelMatcher.Sequence(terms.map { raw ->
            val alternatives = raw.split('|').map(String::trim).filter(String::isNotEmpty).toSet()
            require(alternatives.isNotEmpty())
            Term.AnyOf(alternatives)
        })
    }
    fun sequence(vararg terms: Term) {
        matcher = ModelMatcher.Sequence(terms.toList())
    }
    fun excluding(include: ModelMatcher, exclude: ModelMatcher) {
        matcher = ModelMatcher.Excluding(include, exclude)
    }
    fun kind(value: ModelKind) { kind = value }
    fun modalities(input: Set<ModelModality>, output: Set<ModelModality>) {
        capabilities = ModelCapabilities(inputModalities = input, outputModalities = output)
    }
    fun abilities(vararg values: ModelCapability) {
        val existing = capabilities ?: ModelCapabilities()
        capabilities = existing.copy(capabilities = existing.capabilities + values)
    }
    fun limits(contextWindow: Long? = null, maxOutput: Long? = null) {
        limits = ModelLimits(contextWindow, maxOutput)
    }

    internal fun build(): ModelRule = ModelRule(
        id = id,
        priority = priority,
        matcher = requireNotNull(matcher) { "Model rule '$id' has no matcher" },
        kind = kind,
        capabilities = capabilities,
        limits = limits
    )
}

fun modelRule(id: String, block: ModelRuleBuilder.() -> Unit): ModelRule =
    ModelRuleBuilder(id).apply(block).build()

fun tokenPattern(pattern: String): Term = Term.Pattern(Regex(pattern, RegexOption.IGNORE_CASE))

internal fun tokenizeModelId(modelId: String): List<String> {
    val result = ArrayList<String>()
    val token = StringBuilder()
    var previous: Char? = null

    fun flush() {
        if (token.isNotEmpty()) {
            result += token.toString().lowercase()
            token.setLength(0)
        }
    }

    modelId.forEach { current ->
        val prev = previous
        val sameClass = prev != null &&
            ((prev.isLetter() && current.isLetter()) ||
                (prev.isDigit() && current.isDigit()))
        if (current.isLetterOrDigit()) {
            if (!sameClass) flush()
            token.append(current)
        } else {
            flush()
        }
        previous = current
    }
    flush()
    return result
}
