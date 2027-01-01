package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorIntelligentFeatureRegistryTest {

    @Test
    fun registrationIsIdempotentAndUnregisterClosesFeature() {
        val registry = ZeroEditorIntelligentFeatureRegistry()
        val feature = FakeFeature()

        assertTrue(registry.register(feature))
        assertFalse(registry.register(feature))
        assertEquals(1, registry.size)
        assertTrue(registry.unregister(feature))
        assertEquals(1, feature.closeCount)
        assertEquals(0, registry.size)
        registry.close()
    }

    @Test
    fun closingRegistryClosesEveryFeatureAndRejectsNewOnes() {
        val registry = ZeroEditorIntelligentFeatureRegistry()
        val first = FakeFeature()
        val second = FakeFeature()
        registry.register(first)
        registry.register(second)

        registry.close()
        registry.close()

        assertEquals(1, first.closeCount)
        assertEquals(1, second.closeCount)
        assertFalse(registry.register(FakeFeature()))
    }

    private class FakeFeature : ZeroEditorIntelligentFeature {
        override val isEnabled: Boolean = true
        var closeCount: Int = 0
            private set

        override fun close() {
            closeCount++
        }
    }
}
