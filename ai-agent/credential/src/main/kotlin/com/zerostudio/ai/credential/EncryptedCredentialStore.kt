package com.zerostudio.ai.credential

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedCredentialStore(
    private val backend: CredentialBlobBackend,
    private val keys: CredentialKeyProvider,
    private val clock: () -> Long = System::currentTimeMillis
) : CredentialStore {
    private val mutex = Mutex()

    override suspend fun put(
        label: String,
        kind: String,
        secret: String,
        expiresAtEpochMillis: Long?,
        id: CredentialId
    ): CredentialMetadata = withContext(Dispatchers.IO) {
        require(label.isNotBlank())
        require(kind.isNotBlank())
        require(secret.isNotEmpty())
        require(expiresAtEpochMillis == null || expiresAtEpochMillis > clock())
        mutex.withLock {
            val previous = backend.read(id)?.let { blob ->
                try {
                    decrypt(id, blob)
                } finally {
                    blob.fill(0)
                }
            }
            val now = clock()
            val metadata = CredentialMetadata(
                id = id,
                label = label,
                kind = kind,
                createdAtEpochMillis = previous?.metadata?.createdAtEpochMillis ?: now,
                updatedAtEpochMillis = now,
                expiresAtEpochMillis = expiresAtEpochMillis
            )
            val plaintext = encode(CredentialValue(metadata, secret))
            val encrypted = try {
                encrypt(id, plaintext)
            } finally {
                plaintext.fill(0)
            }
            try {
                backend.write(id, encrypted)
            } finally {
                encrypted.fill(0)
            }
            metadata
        }
    }

    override suspend fun get(id: CredentialId): CredentialValue = withContext(Dispatchers.IO) {
        mutex.withLock {
            val blob = backend.read(id) ?: throw CredentialException.NotFound(id)
            val value = try {
                decrypt(id, blob)
            } finally {
                blob.fill(0)
            }
            if (value.metadata.expiresAtEpochMillis?.let { it <= clock() } == true) {
                throw CredentialException.Expired(id)
            }
            value
        }
    }

    override suspend fun metadata(): List<CredentialMetadata> = withContext(Dispatchers.IO) {
        mutex.withLock {
            backend.listIds().mapNotNull { id ->
                val blob = backend.read(id) ?: return@mapNotNull null
                try {
                    decrypt(id, blob).metadata
                } catch (_: CredentialException.Corrupt) {
                    null
                } finally {
                    blob.fill(0)
                }
            }.sortedBy(CredentialMetadata::label)
        }
    }

    override suspend fun delete(id: CredentialId): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { backend.delete(id) }
    }

    private fun encrypt(id: CredentialId, plaintext: ByteArray): ByteArray {
        val cipher = try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, encryptionKey())
                updateAAD(id.value.toByteArray(StandardCharsets.UTF_8))
            }
        } catch (failure: GeneralSecurityException) {
            throw CredentialException.KeyUnavailable(failure)
        }
        val nonce = cipher.iv?.copyOf()
            ?: throw CredentialException.KeyUnavailable(IllegalStateException("AES-GCM provider did not return an IV"))
        if (nonce.size != NONCE_SIZE) {
            nonce.fill(0)
            throw CredentialException.KeyUnavailable(IllegalStateException("AES-GCM provider returned an invalid IV"))
        }
        val ciphertext = try {
            cipher.doFinal(plaintext)
        } catch (failure: GeneralSecurityException) {
            nonce.fill(0)
            throw CredentialException.KeyUnavailable(failure)
        }
        return try {
            ByteArrayOutputStream().use { output ->
                DataOutputStream(output).use { data ->
                    data.writeInt(FORMAT_VERSION)
                    data.writeInt(nonce.size)
                    data.write(nonce)
                    data.writeInt(ciphertext.size)
                    data.write(ciphertext)
                }
                output.toByteArray()
            }
        } finally {
            nonce.fill(0)
            ciphertext.fill(0)
        }
    }

    private fun decrypt(id: CredentialId, blob: ByteArray): CredentialValue = try {
        DataInputStream(ByteArrayInputStream(blob)).use { input ->
            val version = input.readInt()
            if (version != FORMAT_VERSION) throw IllegalStateException("Unsupported credential format: $version")
            val nonceLength = input.readInt()
            if (nonceLength != NONCE_SIZE) throw IllegalStateException("Invalid AES-GCM nonce length")
            val nonce = ByteArray(nonceLength).also(input::readFully)
            val ciphertextLength = input.readInt()
            if (ciphertextLength !in TAG_SIZE_BYTES..MAX_CIPHERTEXT_BYTES || ciphertextLength > input.available()) {
                nonce.fill(0)
                throw IllegalStateException("Invalid encrypted credential length")
            }
            val ciphertext = ByteArray(ciphertextLength).also(input::readFully)
            if (input.available() != 0) {
                nonce.fill(0)
                ciphertext.fill(0)
                throw IllegalStateException("Trailing encrypted credential data")
            }
            val plaintext = try {
                cipher(Cipher.DECRYPT_MODE, encryptionKey(), nonce, id).doFinal(ciphertext)
            } catch (failure: GeneralSecurityException) {
                throw CredentialException.Corrupt(failure)
            } finally {
                nonce.fill(0)
                ciphertext.fill(0)
            }
            try {
                decode(plaintext, id)
            } finally {
                plaintext.fill(0)
            }
        }
    } catch (failure: CredentialException) {
        throw failure
    } catch (failure: Exception) {
        throw CredentialException.Corrupt(failure)
    }

    private fun encryptionKey(): SecretKey = try {
        keys.getOrCreateKey()
    } catch (failure: Exception) {
        throw CredentialException.KeyUnavailable(failure)
    }

    private fun cipher(mode: Int, key: SecretKey, nonce: ByteArray, id: CredentialId): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
            init(mode, key, GCMParameterSpec(TAG_SIZE_BITS, nonce))
            updateAAD(id.value.toByteArray(StandardCharsets.UTF_8))
        }

    private fun encode(value: CredentialValue): ByteArray =
        ByteArrayOutputStream().use { output ->
            DataOutputStream(output).use { data ->
                data.writeUTF(value.metadata.label)
                data.writeUTF(value.metadata.kind)
                data.writeLong(value.metadata.createdAtEpochMillis)
                data.writeLong(value.metadata.updatedAtEpochMillis)
                data.writeBoolean(value.metadata.expiresAtEpochMillis != null)
                value.metadata.expiresAtEpochMillis?.let(data::writeLong)
                val secretBytes = value.secret.toByteArray(StandardCharsets.UTF_8)
                try {
                    data.writeInt(secretBytes.size)
                    data.write(secretBytes)
                } finally {
                    secretBytes.fill(0)
                }
            }
            output.toByteArray()
        }

    private fun decode(plaintext: ByteArray, id: CredentialId): CredentialValue =
        DataInputStream(ByteArrayInputStream(plaintext)).use { data ->
            val label = data.readUTF()
            val kind = data.readUTF()
            val created = data.readLong()
            val updated = data.readLong()
            val expiry = if (data.readBoolean()) data.readLong() else null
            val secretLength = data.readInt()
            if (secretLength !in 1..MAX_SECRET_BYTES || secretLength > data.available()) {
                throw IllegalStateException("Invalid credential secret length")
            }
            val secretBytes = ByteArray(secretLength).also(data::readFully)
            if (data.available() != 0) {
                secretBytes.fill(0)
                throw IllegalStateException("Trailing credential plaintext")
            }
            try {
                CredentialValue(
                    metadata = CredentialMetadata(
                        id = id,
                        label = label,
                        kind = kind,
                        createdAtEpochMillis = created,
                        updatedAtEpochMillis = updated,
                        expiresAtEpochMillis = expiry
                    ),
                    secret = secretBytes.toString(StandardCharsets.UTF_8)
                )
            } finally {
                secretBytes.fill(0)
            }
        }

    private companion object {
        const val FORMAT_VERSION = 1
        const val NONCE_SIZE = 12
        const val TAG_SIZE_BITS = 128
        const val TAG_SIZE_BYTES = 16
        const val MAX_SECRET_BYTES = 4 * 1024 * 1024
        const val MAX_CIPHERTEXT_BYTES = MAX_SECRET_BYTES + 64 * 1024
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
