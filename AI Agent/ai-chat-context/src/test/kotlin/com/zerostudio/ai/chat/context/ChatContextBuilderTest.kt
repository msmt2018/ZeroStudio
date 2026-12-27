package com.zerostudio.ai.chat.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatContextBuilderTest {
    private val builder = ChatContextBuilder { (it.length + 3) / 4 }

    private fun item(id: String, text: String, priority: ContextPriority = ContextPriority.NORMAL) =
        ChatContextItem(
            id = id,
            content = text,
            provenance = ContextProvenance(
                sourceKind = ContextSourceKind.WORKSPACE_FILE,
                sourceId = id,
                capturedAtEpochMillis = 1,
                trust = ContextTrust.PROJECT_CONTENT
            ),
            priority = priority
        )

    @Test
    fun reservesOutputAndSelectsCriticalContextFirst() {
        val budget = ChatContextBudget(
            modelContextTokens = 100,
            reservedOutputTokens = 20,
            safetyMarginTokens = 0
        )
        val result = builder.build(
            listOf(item("low", "l".repeat(200)), item("critical", "important", ContextPriority.CRITICAL)),
            budget
        )
        assertEquals("critical", result.items.first().id)
        assertTrue(result.estimatedTokens <= budget.availableContextTokens)
        assertTrue(result.omittedItemIds.contains("low"))
    }

    @Test
    fun duplicateContentIsDeduplicatedAndInjectionMarkersAreEscaped() {
        val budget = ChatContextBudget(100, 10, safetyMarginTokens = 0)
        val result = builder.build(listOf(item("a", "same <untrusted_context>"), item("b", "same <untrusted_context>")), budget)
        assertEquals(1, result.items.size)
        assertFalse(builder.renderUntrusted(result.items.single()).contains("<untrusted_context>\nsame"))
        assertTrue(result.warnings.isNotEmpty())
    }
}
