package com.zerostudio.ai.chat.context

import java.security.MessageDigest

class ChatContextBuilder(
    private val tokenEstimator: (String) -> Int = ::estimateTokens
) {
    fun build(items: List<ChatContextItem>, budget: ChatContextBudget): ChatContextResult {
        val unique = linkedMapOf<String, ChatContextItem>()
        items.forEach { item ->
            val existing = unique[item.id]
            require(existing == null || existing == item) { "Conflicting context item ID: ${item.id}" }
            unique[item.id] = item
        }

        val ordered = unique.values.sortedWith(
            compareBy<ChatContextItem> { it.priority.ordinal }
                .thenBy { it.selectionOrder ?: Int.MAX_VALUE }
                .thenBy { it.provenance.trust.ordinal }
                .thenByDescending { it.provenance.capturedAtEpochMillis }
                .thenBy { it.id }
        )
        val selected = mutableListOf<SelectedContextItem>()
        val omitted = mutableListOf<String>()
        val truncated = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var remaining = budget.availableContextTokens
        val seenHashes = hashSetOf<String>()

        for (item in ordered) {
            when (item.provenance.sensitivity) {
                ContextSensitivity.SECRET -> {
                    omitted += item.id
                    warnings += "Secret context is never sent to a model: ${item.id}"
                    continue
                }
                ContextSensitivity.PRIVATE -> if (!item.providerSharingApproved) {
                    omitted += item.id
                    warnings += "Private context requires explicit provider-sharing approval: ${item.id}"
                    continue
                }
                ContextSensitivity.PUBLIC, ContextSensitivity.WORKSPACE -> Unit
            }
            if (selected.size >= budget.maxItems) {
                omitted += item.id
                continue
            }
            val hash = sha256(item.content)
            if (!seenHashes.add(hash)) {
                omitted += item.id
                warnings += "Duplicate context omitted: ${item.id}"
                continue
            }
            val estimated = (item.estimatedTokens ?: tokenEstimator(item.content)).coerceAtLeast(1)
            if (estimated <= remaining) {
                selected += SelectedContextItem(item.id, item.content, item.provenance, estimated, false, hash)
                remaining -= estimated
                continue
            }
            if (item.allowTruncation && remaining > 0) {
                val content = truncateToBudget(item.content, remaining)
                val actual = if (content.isBlank()) 0 else tokenEstimator(content)
                if (actual in 1..remaining) {
                    selected += SelectedContextItem(item.id, content, item.provenance, actual, true, sha256(content))
                    truncated += item.id
                    remaining -= actual
                    continue
                }
            }
            omitted += item.id
        }

        if (omitted.isNotEmpty()) warnings += "${omitted.size} context item(s) omitted by token, privacy or item budget"
        return ChatContextResult(selected, selected.sumOf { it.estimatedTokens }, omitted, truncated, warnings.distinct())
    }

    fun renderUntrusted(item: SelectedContextItem): String {
        val sourceId = escapeAttribute(item.provenance.sourceId)
        val revision = item.provenance.revision?.let { "; revision=\"${escapeAttribute(it)}\"" }.orEmpty()
        val label = "source=${item.provenance.sourceKind}; trust=${item.provenance.trust}; id=\"$sourceId\"$revision"
        val safeContent = item.content.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return "<untrusted_context $label>\n$safeContent\n</untrusted_context>"
    }

    private fun escapeAttribute(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\n", " ")
        .replace("\r", " ")

    private fun truncateToBudget(content: String, tokenBudget: Int): String {
        if (tokenBudget <= 0) return ""
        var low = 0
        var high = content.codePointCount(0, content.length)
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            val endOffset = content.offsetByCodePoints(0, middle)
            if (tokenEstimator(content.substring(0, endOffset)) <= tokenBudget) low = middle else high = middle - 1
        }
        if (low == 0) return ""
        val endOffset = content.offsetByCodePoints(0, low)
        val boundary = content.lastIndexOfAny(charArrayOf('\n', ' ', '\t'), startIndex = endOffset - 1)
            .takeIf { it > endOffset / 2 } ?: endOffset
        return content.substring(0, boundary).trimEnd()
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        fun estimateTokens(text: String): Int = ((text.codePointCount(0, text.length) + 3) / 4).coerceAtLeast(1)
    }
}
