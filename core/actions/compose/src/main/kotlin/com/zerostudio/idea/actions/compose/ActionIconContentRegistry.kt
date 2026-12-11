package com.zerostudio.idea.actions.compose

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.zerostudio.idea.actions.core.model.ActionIcon
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Host implementation for a single typed icon route. A resolver must be stateless with respect to
 * action execution and should use only its host-owned resource/extension services.
 */
interface ActionIconResolver {
    val key: ActionIconResolverKey

    @Composable
    fun Content(
        icon: ActionIcon,
        modifier: Modifier,
        contentDescription: String?,
    )
}

/**
 * Thread-safe icon resolver registry and Compose content dispatcher.
 *
 * Registry mutation publishes immutable snapshots; compositions read one snapshot per invocation.
 * Duplicate keys are rejected. Registration handles are generation-safe, so closing an obsolete
 * handle cannot unregister a resolver subsequently installed under the same key.
 *
 * The registry is explicitly closeable and should be owned by a stable host scope rather than by a
 * menu or transient composable. The fallback is intentionally visible and accessible when a
 * descriptor has no registered resolver, avoiding silent blank actions.
 */
class ActionIconContentRegistry : ActionIconContent, AutoCloseable {
    private data class Entry(
        val generation: Long,
        val resolver: ActionIconResolver,
    )

    private data class Snapshot(
        val version: Long,
        val entries: Map<ActionIconResolverKey, Entry>,
    )

    private val lock = Any()
    private val generations = AtomicLong(0L)
    private val snapshot = AtomicReference(Snapshot(0L, emptyMap()))
    // Compose observes this revision so runtime provider registration changes re-render consumers.
    private val composeRevision = mutableStateOf(0L)
    @Volatile
    private var closed = false

    val version: Long
        get() = snapshot.get().version

    val registeredKeys: Set<ActionIconResolverKey>
        get() = Collections.unmodifiableSet(snapshot.get().entries.keys.toSet())

    fun register(resolver: ActionIconResolver): Registration {
        synchronized(lock) {
            check(!closed) { "Icon resolver registry is closed" }
            val current = snapshot.get()
            require(resolver.key !in current.entries) {
                "An icon resolver is already registered for key '${resolver.key}'"
            }
            val generation = generations.incrementAndGet()
            val nextEntries = current.entries.toMutableMap().apply {
                put(resolver.key, Entry(generation, resolver))
            }
            val nextVersion = current.version + 1L
            snapshot.set(Snapshot(nextVersion, Collections.unmodifiableMap(nextEntries)))
            composeRevision.value = nextVersion
            return Registration(resolver.key, generation) {
                unregister(resolver.key, generation)
            }
        }
    }

    /** Removes only the resolver generation created by the associated registration handle. */
    private fun unregister(key: ActionIconResolverKey, generation: Long): Boolean =
        synchronized(lock) {
            if (closed) return@synchronized false
            val current = snapshot.get()
            val existing = current.entries[key] ?: return@synchronized false
            if (existing.generation != generation) return@synchronized false
            val nextEntries = current.entries.toMutableMap().apply { remove(key) }
            val nextVersion = current.version + 1L
            snapshot.set(Snapshot(nextVersion, Collections.unmodifiableMap(nextEntries)))
            composeRevision.value = nextVersion
            true
        }

    @Composable
    override fun Content(
        icon: ActionIcon,
        modifier: Modifier,
        contentDescription: String?,
    ) {
        composeRevision.value // Subscribe this composition to resolver registry mutations.
        val current = snapshot.get()
        val resolver = current.entries[icon.resolverKey()]?.resolver
        if (resolver != null) {
            resolver.Content(icon, modifier, contentDescription)
        } else {
            Text(
                text = "◇",
                modifier = modifier.semantics {
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                },
            )
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            val current = snapshot.get()
            val nextVersion = current.version + 1L
            snapshot.set(Snapshot(nextVersion, emptyMap()))
            composeRevision.value = nextVersion
        }
    }

    class Registration internal constructor(
        val key: ActionIconResolverKey,
        val generation: Long,
        private val unregisterAction: () -> Boolean,
    ) : AutoCloseable {
        private val closed = AtomicReference(false)

        /** Returns true only if this handle removed the exact active resolver generation. */
        fun unregister(): Boolean {
            if (!closed.compareAndSet(false, true)) return false
            return unregisterAction()
        }

        override fun close() {
            unregister()
        }
    }
}
