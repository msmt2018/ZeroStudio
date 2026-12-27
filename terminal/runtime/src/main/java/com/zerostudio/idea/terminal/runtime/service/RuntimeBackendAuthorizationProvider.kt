package com.zerostudio.idea.terminal.runtime.service

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeBackendAuthorization
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessRequester
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessStatus
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessCoordinator
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.session.RuntimeBackendAuthorizationVerifier
import java.io.Closeable
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Issues short-lived, single-use Chroot grants after an explicit UI consent
 * action and a successful su authorization probe.
 *
 * Tokens are random opaque capabilities. Their bindings are held only in this
 * service process; after process death every outstanding token becomes invalid.
 * No caller-supplied boolean is accepted as proof of root authorization.
 */
class RuntimeBackendAuthorizationProvider(
    private val rootAccessRequester: RootAccessRequester = RootAccessCoordinator(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val tokenLifetimeMillis: Long = DEFAULT_TOKEN_LIFETIME_MILLIS,
) : RuntimeBackendAuthorizationVerifier, Closeable {
    private val random = SecureRandom()
    private val grants = ConcurrentHashMap<String, Grant>()
    private val closed = AtomicBoolean(false)

    init {
        require(tokenLifetimeMillis in 5_000L..120_000L)
    }

    fun authorizeChroot(
        userConfirmed: Boolean,
        rootfsId: RootfsId,
        sessionId: RuntimeSessionId,
        clientId: RuntimeClientId,
    ): RuntimeBackendAuthorization {
        check(!closed.get()) { "Backend authorization provider is closed" }
        if (!userConfirmed) {
            return RuntimeBackendAuthorization(
                backendId = TerminalBackendId.CHROOT.persistedValue,
                authorized = false,
            )
        }
        val rootResult = rootAccessRequester.requestRootAccess(
            userConfirmed = true,
            timeoutMillis = ROOT_ACCESS_TIMEOUT_MILLIS,
        )
        if (!rootResult.isGranted || rootResult.status != RootAccessStatus.GRANTED) {
            return RuntimeBackendAuthorization(
                backendId = TerminalBackendId.CHROOT.persistedValue,
                authorized = false,
            )
        }

        val tokenBytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = tokenBytes.joinToString(separator = "") { byte ->
            val value = byte.toInt() and 0xff
            HEX[value ushr 4].toString() + HEX[value and 0x0f]
        }
        val expiresAt = clock() + tokenLifetimeMillis
        synchronized(grants) {
            check(!closed.get()) { "Backend authorization provider is closed" }
            purgeExpired()
            check(grants.size < MAX_PENDING_GRANTS) { "Too many pending Chroot authorization grants" }
            grants[token] = Grant(
                rootfsId = rootfsId.value,
                sessionId = sessionId.value,
                clientId = clientId.value,
                expiresAtEpochMillis = expiresAt,
            )
        }
        return RuntimeBackendAuthorization(
            backendId = TerminalBackendId.CHROOT.persistedValue,
            authorized = true,
            authorizationToken = token,
            expiresAtEpochMillis = expiresAt,
        )
    }

    override fun isAuthorized(
        token: String,
        request: RuntimeSessionRequest,
        rootfs: InstalledRootfs,
    ): Boolean {
        if (closed.get() || token.length !in MIN_TOKEN_LENGTH..MAX_TOKEN_LENGTH) return false
        val grant = grants[token] ?: return false
        if (grant.expiresAtEpochMillis <= clock() ||
            (request.backendId ?: rootfs.backendId).equals(TerminalBackendId.CHROOT.persistedValue, ignoreCase = true).not() ||
            request.sessionId?.value != grant.sessionId ||
            request.rootfsId.value != grant.rootfsId ||
            rootfs.rootfsId != grant.rootfsId ||
            request.clientId.value != grant.clientId
        ) {
            grants.remove(token, grant)
            return false
        }
        return grants.remove(token, grant)
    }

    private fun purgeExpired() {
        val now = clock()
        grants.entries.forEach { entry ->
            if (entry.value.expiresAtEpochMillis <= now) grants.remove(entry.key, entry.value)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(grants) { grants.clear() }
    }

    private data class Grant(
        val rootfsId: String,
        val sessionId: String,
        val clientId: String,
        val expiresAtEpochMillis: Long,
    )

    private companion object {
        const val TOKEN_BYTES = 32
        const val MIN_TOKEN_LENGTH = 64
        const val MAX_TOKEN_LENGTH = 64
        const val HEX = "0123456789abcdef"
        const val DEFAULT_TOKEN_LIFETIME_MILLIS = 60_000L
        const val ROOT_ACCESS_TIMEOUT_MILLIS = 60_000L
        const val MAX_PENDING_GRANTS = 128
    }
}
