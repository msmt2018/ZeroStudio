package com.zerostudio.ai.credential

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.Key
import java.util.Arrays
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class EncryptedCredentialStoreTest {
    @Test
    fun roundTripsEncryptedCredentialAndMetadata() = runBlocking {
        val backend = MemoryBackend()
        val store = EncryptedCredentialStore(backend, TestKeyProvider())
        val id = CredentialId.create()

        val saved = store.put("OpenAI", "api-key", "secret-value", id = id)
        val restored = store.get(id)

        assertEquals(saved, restored.metadata)
        assertEquals("secret-value", restored.secret)
        assertEquals(saved, store.metadata().single())
        assertNotEquals("secret-value", backend.read(id)!!.decodeToString())
    }

    @Test
    fun updatePreservesCreationTimeAndRotatesCiphertext() = runBlocking {
        var now = 100L
        val backend = MemoryBackend()
        val store = EncryptedCredentialStore(backend, TestKeyProvider(), clock = { now })
        val id = CredentialId.create()
        val first = store.put("Token", "oauth", "first", id = id)
        val firstBlob = backend.read(id)!!.let { Arrays.copyOf(it, it.size) }
        now = 200L
        val second = store.put("Token", "oauth", "second", id = id)

        assertEquals(first.createdAtEpochMillis, second.createdAtEpochMillis)
        assertEquals(200L, second.updatedAtEpochMillis)
        assertEquals("second", store.get(id).secret)
        assertFalse(firstBlob.contentEquals(backend.read(id)!!))
    }

    @Test
    fun deleteRemovesCredential() = runBlocking {
        val backend = MemoryBackend()
        val store = EncryptedCredentialStore(backend, TestKeyProvider())
        val id = store.put("Token", "api-key", "value").id

        assertTrue(store.delete(id))
        assertFalse(store.delete(id))
        assertTrue(runCatching { store.get(id) }.exceptionOrNull() is CredentialException.NotFound)
    }

    @Test
    fun expiredCredentialsAreNotResolved() = runBlocking {
        val backend = MemoryBackend()
        val keys = TestKeyProvider()
        val store = EncryptedCredentialStore(backend, keys, clock = { 500L })
        val id = store.put("Short lived", "oauth", "token", expiresAtEpochMillis = 600L).id
        val expiredStore = EncryptedCredentialStore(backend, keys, clock = { 700L })

        assertTrue(runCatching { expiredStore.get(id) }.exceptionOrNull() is CredentialException.Expired)
    }

    @Test
    fun credentialIdIsAuthenticatedAsAssociatedData() = runBlocking {
        val backend = MemoryBackend()
        val store = EncryptedCredentialStore(backend, TestKeyProvider())
        val id = store.put("One", "api-key", "value").id
        val other = CredentialId.create()
        backend.copy(id, other)
        val failure = runCatching { store.get(other) }.exceptionOrNull()

        assertTrue(failure is CredentialException.Corrupt)
    }

    private class MemoryBackend : CredentialBlobBackend {
        private val values = linkedMapOf<CredentialId, ByteArray>()
        override suspend fun read(id: CredentialId): ByteArray? = values[id]?.copyOf()
        override suspend fun write(id: CredentialId, encryptedBlob: ByteArray) {
            values[id]?.fill(0)
            values[id] = encryptedBlob.copyOf()
        }
        override suspend fun delete(id: CredentialId): Boolean = values.remove(id)?.let {
            it.fill(0)
            true
        } ?: false
        override suspend fun listIds(): List<CredentialId> = values.keys.toList()
        fun copy(from: CredentialId, to: CredentialId) { values[to] = values.getValue(from).copyOf() }
    }

    private class TestKeyProvider : CredentialKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun getOrCreateKey(): SecretKey = key
    }
}
