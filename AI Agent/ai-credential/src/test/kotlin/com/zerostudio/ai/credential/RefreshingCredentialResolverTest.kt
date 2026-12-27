package com.zerostudio.ai.credential

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyGenerator
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey

class RefreshingCredentialResolverTest {
    @Test
    fun refreshesOnceAndCachesAccessTokenUntilNearExpiry() = runBlocking {
        var now = 10_000L
        val store = EncryptedCredentialStore(MemoryBackend(), TestKeyProvider(), clock = { now })
        val id = store.put("Google", "oauth-refresh-token", "refresh-old").id
        val calls = AtomicInteger()
        val resolver = RefreshingCredentialResolver(
            store = store,
            refresher = OAuthTokenRefresher {
                calls.incrementAndGet()
                OAuthTokenRefreshResult("access-1", expiresInSeconds = 3_600)
            },
            clock = { now }
        )

        assertEquals("access-1", resolver.resolve(id.value))
        assertEquals("access-1", resolver.resolve(id.value))
        assertEquals(1, calls.get())

        now += 3_550_000L
        assertEquals("access-1", resolver.resolve(id.value))
        assertEquals(2, calls.get())
    }

    @Test
    fun rotatedRefreshTokenIsPersistedBeforeReturningAccessToken() = runBlocking {
        val store = EncryptedCredentialStore(MemoryBackend(), TestKeyProvider())
        val id = store.put("Google", "oauth-refresh-token", "refresh-old").id
        val resolver = RefreshingCredentialResolver(
            store,
            OAuthTokenRefresher {
                OAuthTokenRefreshResult("access-new", 3_600, "refresh-rotated")
            }
        )

        assertEquals("access-new", resolver.resolve(id.value))
        assertEquals("refresh-rotated", store.get(id).secret)
    }

    @Test
    fun concurrentRefreshRequestsShareOneRefreshOperation() = runBlocking {
        val store = EncryptedCredentialStore(MemoryBackend(), TestKeyProvider())
        val id = store.put("Google", "oauth-refresh-token", "refresh-token").id
        val calls = AtomicInteger()
        val resolver = RefreshingCredentialResolver(
            store,
            OAuthTokenRefresher {
                calls.incrementAndGet()
                delay(30)
                OAuthTokenRefreshResult("shared-access", 3_600)
            }
        )

        coroutineScope {
            val results = (0 until 12).map { async { resolver.resolve(id.value) } }
            assertTrue(results.all { it.await() == "shared-access" })
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun ordinaryApiKeyDoesNotInvokeOAuthRefresher() = runBlocking {
        val store = EncryptedCredentialStore(MemoryBackend(), TestKeyProvider())
        val id = store.put("OpenAI", "api-key", "sk-provider").id
        val resolver = RefreshingCredentialResolver(
            store,
            OAuthTokenRefresher { error("OAuth refresh must not run for API keys") }
        )

        assertEquals("sk-provider", resolver.resolve(id.value))
        assertNull(resolver.resolve("invalid-reference"))
    }

    private class MemoryBackend : CredentialBlobBackend {
        private val records = mutableMapOf<CredentialId, ByteArray>()
        override suspend fun read(id: CredentialId): ByteArray? = records[id]?.copyOf()
        override suspend fun write(id: CredentialId, encryptedBlob: ByteArray) {
            records[id]?.fill(0)
            records[id] = encryptedBlob.copyOf()
        }
        override suspend fun delete(id: CredentialId): Boolean =
            records.remove(id)?.let { it.fill(0); true } ?: false
        override suspend fun listIds(): List<CredentialId> = records.keys.toList()
    }

    private class TestKeyProvider : CredentialKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun getOrCreateKey(): SecretKey = key
    }
}
