package com.zerostudio.ai.credential

import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

data class OAuthTokenRefreshResult(
    val accessToken: String,
    val expiresInSeconds: Long,
    val rotatedRefreshToken: String? = null
) {
    init {
        require(accessToken.isNotBlank())
        require(expiresInSeconds > 0)
        require(rotatedRefreshToken == null || rotatedRefreshToken.isNotBlank())
    }

    override fun toString(): String =
        "OAuthTokenRefreshResult(accessToken=<redacted>, expiresInSeconds=$expiresInSeconds, rotatedRefreshToken=<redacted>)"
}

fun interface OAuthTokenRefresher {
    suspend fun refresh(refreshToken: String): OAuthTokenRefreshResult
}

/**
 * Resolves regular credentials directly and refreshes OAuth refresh-token records on
 * demand. Refresh operations are single-flight per credential ID; rotated refresh tokens
 * are persisted before the new access token is returned.
 */
class RefreshingCredentialResolver(
    private val store: CredentialStore,
    private val refresher: OAuthTokenRefresher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refreshSkewMillis: Long = 60_000L
) : ProviderCredentialResolver {
    private val locks = ConcurrentHashMap<CredentialId, Mutex>()
    private val cache = ConcurrentHashMap<CredentialId, CachedAccessToken>()

    init {
        require(refreshSkewMillis >= 0)
    }

    override suspend fun resolve(credentialRef: String): String? {
        val id = runCatching { CredentialId(credentialRef) }.getOrNull() ?: return null
        val initial = load(id) ?: return null
        if (initial.metadata.kind != OAUTH_REFRESH_TOKEN_KIND) return initial.secret

        val candidate = Mutex()
        val lock = locks.putIfAbsent(id, candidate) ?: candidate
        return lock.withLock {
            val current = load(id) ?: return@withLock null
            if (current.metadata.kind != OAUTH_REFRESH_TOKEN_KIND) return@withLock current.secret

            val now = clock()
            cache[id]?.takeIf { it.isUsable(now, refreshSkewMillis) }?.let {
                return@withLock it.accessToken
            }

            val refreshed = refresher.refresh(current.secret)
            if (refreshed.expiresInSeconds > Long.MAX_VALUE / MILLIS_PER_SECOND) {
                throw IllegalArgumentException("OAuth access-token lifetime is too large")
            }
            val lifetimeMillis = refreshed.expiresInSeconds * MILLIS_PER_SECOND
            if (now > Long.MAX_VALUE - lifetimeMillis) {
                throw IllegalArgumentException("OAuth access-token expiry overflows epoch time")
            }
            val expiresAt = now + lifetimeMillis
            val rotatedRefreshToken = refreshed.rotatedRefreshToken
                ?.takeIf { it != current.secret }
            if (rotatedRefreshToken != null) {
                store.put(
                    label = current.metadata.label,
                    kind = current.metadata.kind,
                    secret = rotatedRefreshToken,
                    expiresAtEpochMillis = current.metadata.expiresAtEpochMillis,
                    id = id
                )
            }
            cache[id] = CachedAccessToken(refreshed.accessToken, expiresAt, lifetimeMillis)
            refreshed.accessToken
        }
    }

    fun invalidate(credentialRef: String) {
        val id = runCatching { CredentialId(credentialRef) }.getOrNull() ?: return
        cache.remove(id)
    }

    private suspend fun load(id: CredentialId): CredentialValue? = try {
        store.get(id)
    } catch (_: CredentialException.NotFound) {
        null
    } catch (_: CredentialException.Expired) {
        null
    } catch (failure: CancellationException) {
        throw failure
    }

    private data class CachedAccessToken(
        val accessToken: String,
        val expiresAtEpochMillis: Long,
        val lifetimeMillis: Long
    ) {
        fun isUsable(now: Long, configuredSkewMillis: Long): Boolean {
            val effectiveSkew = minOf(configuredSkewMillis, lifetimeMillis / 5)
            return now < expiresAtEpochMillis - effectiveSkew
        }
    }

    private companion object {
        const val OAUTH_REFRESH_TOKEN_KIND = "oauth-refresh-token"
        const val MILLIS_PER_SECOND = 1_000L
    }
}
