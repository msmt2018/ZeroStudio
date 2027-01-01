package com.zerostudio.idea.editor.api

/**
 * A view-scoped intelligent editor feature. Implementations must release every event subscription,
 * callback and owned resource from [close].
 */
interface ZeroEditorIntelligentFeature : AutoCloseable {
    val isEnabled: Boolean
}

/**
 * Owns intelligent features attached to one editor instance.
 *
 * Registration is identity-based and idempotent. Closing the registry closes every registered
 * feature exactly once and rejects future registrations.
 */
class ZeroEditorIntelligentFeatureRegistry : AutoCloseable {

    private val lock = Any()
    private val features = LinkedHashSet<ZeroEditorIntelligentFeature>()
    private var closed = false

    val size: Int
        get() = synchronized(lock) { features.size }

    fun register(feature: ZeroEditorIntelligentFeature): Boolean {
        synchronized(lock) {
            if (closed) {
                feature.close()
                return false
            }
            if (!features.add(feature)) return false
            return true
        }
    }

    fun unregister(feature: ZeroEditorIntelligentFeature): Boolean {
        val removed = synchronized(lock) { features.remove(feature) }
        if (removed) feature.close()
        return removed
    }

    fun snapshot(): List<ZeroEditorIntelligentFeature> =
        synchronized(lock) { features.toList() }

    override fun close() {
        val owned = synchronized(lock) {
            if (closed) return
            closed = true
            features.toList().also { features.clear() }
        }
        owned.forEach { feature ->
            runCatching { feature.close() }
        }
    }
}
