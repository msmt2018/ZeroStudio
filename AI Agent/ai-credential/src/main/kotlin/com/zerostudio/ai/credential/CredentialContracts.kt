package com.zerostudio.ai.credential

import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import kotlinx.coroutines.CancellationException
import java.util.UUID
import javax.crypto.SecretKey

@JvmInline
value class CredentialId(val value: String) {
    init {
        require(runCatching { UUID.fromString(value) }.isSuccess) {
            "Credential ID must be a UUID"
        }
    }

    companion object {
        fun create(): CredentialId = CredentialId(UUID.randomUUID().toString())
    }
}

data class CredentialMetadata(
    val id: CredentialId,
    val label: String,
    val kind: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long? = null
) {
    init {
        require(label.isNotBlank())
        require(kind.isNotBlank())
        require(createdAtEpochMillis >= 0)
        require(updatedAtEpochMillis >= createdAtEpochMillis)
        require(expiresAtEpochMillis == null || expiresAtEpochMillis > 0)
    }
}

data class CredentialValue(
    val metadata: CredentialMetadata,
    val secret: String
) {
    override fun toString(): String = "CredentialValue(metadata=$metadata, secret=<redacted>)"
}

sealed class CredentialException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause) {
    class NotFound(id: CredentialId) : CredentialException("Credential not found: $id")
    class Expired(id: CredentialId) : CredentialException("Credential expired: $id")
    class Corrupt(cause: Throwable) : CredentialException("Credential data is corrupt", cause)
    class KeyUnavailable(cause: Throwable) : CredentialException("Credential encryption key is unavailable", cause)
}

interface CredentialStore {
    suspend fun put(
        label: String,
        kind: String,
        secret: String,
        expiresAtEpochMillis: Long? = null,
        id: CredentialId = CredentialId.create()
    ): CredentialMetadata

    suspend fun get(id: CredentialId): CredentialValue
    suspend fun metadata(): List<CredentialMetadata>
    suspend fun delete(id: CredentialId): Boolean
}

interface CredentialBlobBackend {
    suspend fun read(id: CredentialId): ByteArray?
    suspend fun write(id: CredentialId, encryptedBlob: ByteArray)
    suspend fun delete(id: CredentialId): Boolean
    suspend fun listIds(): List<CredentialId>
}

fun interface CredentialKeyProvider {
    fun getOrCreateKey(): SecretKey
}

interface DestroyableCredentialKeyProvider : CredentialKeyProvider {
    fun deleteKey()
}

/**
 * Resolves opaque provider credential references. The returned String is required by
 * ProviderCredentialResolver's existing contract; callers must never log or persist it.
 */
class CredentialStoreProviderResolver(
    private val store: CredentialStore
) : ProviderCredentialResolver {
    override suspend fun resolve(credentialRef: String): String? {
        val id = runCatching { CredentialId(credentialRef) }.getOrNull() ?: return null
        return try {
            store.get(id).secret
        } catch (_: CredentialException.NotFound) {
            null
        } catch (_: CredentialException.Expired) {
            null
        } catch (failure: CancellationException) {
            throw failure
        }
    }
}
