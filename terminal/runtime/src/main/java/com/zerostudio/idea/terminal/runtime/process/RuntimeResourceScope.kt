package com.zerostudio.idea.terminal.runtime.process

import java.io.Closeable

/**
 * Owns resources created by one deployment or terminal session.
 *
 * Resources are closed in reverse registration order. Closing is idempotent,
 * registration after close immediately closes the supplied resource, and one
 * failing close operation never prevents the remaining resources from closing.
 */
class RuntimeResourceScope : Closeable {
    private val lock = Any()
    private val resources = ArrayList<Closeable>()

    @Volatile
    private var closed = false

    val isClosed: Boolean
        get() = closed

    fun <T : Closeable> own(resource: T): T {
        val closeImmediately = synchronized(lock) {
            if (closed) {
                true
            } else {
                resources += resource
                false
            }
        }

        if (closeImmediately) {
            resource.close()
        }
        return resource
    }

    override fun close() {
        val toClose = synchronized(lock) {
            if (closed) return
            closed = true
            resources.asReversed().toList().also { resources.clear() }
        }

        var failure: Throwable? = null
        toClose.forEach { resource ->
            try {
                resource.close()
            } catch (error: Throwable) {
                if (failure == null) {
                    failure = error
                } else {
                    failure?.addSuppressed(error)
                }
            }
        }

        failure?.let {
            throw IllegalStateException("One or more runtime resources failed to close", it)
        }
    }
}
