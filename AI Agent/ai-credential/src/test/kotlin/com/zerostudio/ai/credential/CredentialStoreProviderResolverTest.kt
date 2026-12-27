package com.zerostudio.ai.credential

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.KeyGenerator
import javax.crypto.SecretKey

class CredentialStoreProviderResolverTest {
    @Test
    fun resolvesOpaqueCredentialIdAndReturnsOnlySecret() = runBlocking {
        val store = EncryptedCredentialStore(MemoryBackend(), TestKeyProvider())
        val id = store.put("Provider API key", "api-key", "sk-test").id

        assertEquals("sk-test", CredentialStoreProviderResolver(store).resolve(id.value))
    }

    @Test
    fun invalidOrExpiredReferenceIsUnavailable() = runBlocking {
        var now = 100L
        val store = EncryptedCredentialStore(
            MemoryBackend(),
            TestKeyProvider(),
            clock = { now }
        )
        val id = store.put(
            "Short token",
            "oauth-access-token",
            "ya29-short-lived",
            expiresAtEpochMillis = 200L
        ).id
        val resolver = CredentialStoreProviderResolver(store)

        assertNull(resolver.resolve("not-a-uuid"))
        now = 300L
        assertNull(resolver.resolve(id.value))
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
