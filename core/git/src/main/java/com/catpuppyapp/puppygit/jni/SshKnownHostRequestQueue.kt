package com.catpuppyapp.puppygit.jni

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe queue of SSH host keys awaiting an explicit trust decision from the host app.
 *
 * The Git core only queues and exposes requests. Rendering a confirmation dialog and
 * returning the user's decision remain responsibilities of the host application.
 */
object SshKnownHostRequestQueue {
    private val mutex = Mutex()
    private val requests = ArrayDeque<SshAskUserUnknownHostRequest>()

    suspend fun add(request: SshAskUserUnknownHostRequest) {
        mutex.withLock { requests.addLast(request) }
    }

    suspend fun poll(): SshAskUserUnknownHostRequest? =
        mutex.withLock { requests.removeFirstOrNull() }

    suspend fun drain(): List<SshAskUserUnknownHostRequest> =
        mutex.withLock {
            buildList {
                while (requests.isNotEmpty()) add(requests.removeFirst())
            }
        }

    suspend fun pendingCount(): Int = mutex.withLock { requests.size }
}
