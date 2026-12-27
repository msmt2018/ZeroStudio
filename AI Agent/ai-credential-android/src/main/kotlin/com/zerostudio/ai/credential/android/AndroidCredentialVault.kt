package com.zerostudio.ai.credential.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.zerostudio.ai.credential.CredentialBlobBackend
import com.zerostudio.ai.credential.CredentialId
import com.zerostudio.ai.credential.CredentialKeyProvider
import com.zerostudio.ai.credential.DestroyableCredentialKeyProvider
import com.zerostudio.ai.credential.EncryptedCredentialStore
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class AndroidKeystoreCredentialKeyProvider(
    private val alias: String = DEFAULT_KEY_ALIAS
) : DestroyableCredentialKeyProvider {
    init {
        require(alias.isNotBlank())
    }

    override fun getOrCreateKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return@synchronized existing

        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
        }.generateKey()
    }

    override fun deleteKey() {
        synchronized(KEY_LOCK) {
            val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        }
    }

    private companion object {
        val KEY_LOCK = Any()
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "zerostudio.ai.credentials.v1"
    }
}

class AndroidFileCredentialBlobBackend(context: Context) : CredentialBlobBackend {
    private val directory = File(context.noBackupFilesDir, "ai-agent/credentials").apply {
        check(isDirectory || mkdirs()) { "Unable to create credential storage directory" }
    }

    override suspend fun read(id: CredentialId): ByteArray? = synchronized(FILE_LOCK) {
        val atomic = AtomicFile(fileFor(id))
        if (!atomic.baseFile.exists()) null
        else atomic.openRead().use { input -> input.readBytes() }
    }

    override suspend fun write(id: CredentialId, encryptedBlob: ByteArray) {
        synchronized(FILE_LOCK) {
            val atomic = AtomicFile(fileFor(id))
            val output = atomic.startWrite()
            try {
                output.write(encryptedBlob)
                output.fd.sync()
                atomic.finishWrite(output)
            } catch (failure: Throwable) {
                atomic.failWrite(output)
                throw failure
            }
        }
    }

    override suspend fun delete(id: CredentialId): Boolean = synchronized(FILE_LOCK) {
        val atomic = AtomicFile(fileFor(id))
        if (!atomic.baseFile.exists()) false else {
            atomic.delete()
            true
        }
    }

    override suspend fun listIds(): List<CredentialId> = synchronized(FILE_LOCK) {
        directory.listFiles()
            .orEmpty()
            .asSequence()
            .filter { it.isFile && it.name.endsWith(FILE_EXTENSION) }
            .mapNotNull { file ->
                runCatching {
                    CredentialId(file.name.removeSuffix(FILE_EXTENSION))
                }.getOrNull()
            }
            .toList()
    }

    private fun fileFor(id: CredentialId): File = File(directory, id.value + FILE_EXTENSION)

    private companion object {
        val FILE_LOCK = Any()
        const val FILE_EXTENSION = ".cred"
    }
}

object AndroidCredentialVault {
    fun create(context: Context): EncryptedCredentialStore {
        val appContext = context.applicationContext
        return EncryptedCredentialStore(
            backend = AndroidFileCredentialBlobBackend(appContext),
            keys = AndroidKeystoreCredentialKeyProvider()
        )
    }
}
