package com.zerostudio.ai.credential.google

import com.zerostudio.ai.credential.CredentialException
import com.zerostudio.ai.credential.CredentialId
import com.zerostudio.ai.credential.CredentialMetadata
import com.zerostudio.ai.credential.CredentialStore
import com.zerostudio.ai.credential.CredentialValue
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleOAuthCredentialManagerTest {
    @Test
    fun persistsOnlyRefreshTokenAndRejectsMissingOfflineGrant() = runBlocking {
        val store = MemoryCredentialStore()
        val manager = GoogleOAuthCredentialManager(
            store,
            GoogleOAuthTokenClient(GoogleOAuthClientConfig("client-id"), OkHttpClient())
        )

        val metadata = manager.persistAuthorizationResult(
            "Google Cloud",
            GoogleOAuthAuthorizationCodeResult(
                accessToken = "short-lived-access",
                expiresInSeconds = 3600,
                refreshToken = "long-lived-refresh",
                idToken = null,
                grantedScope = "cloud-platform"
            )
        )
        assertEquals("oauth-refresh-token", metadata.kind)
        assertEquals("long-lived-refresh", store.value?.secret)
        assertFalse(store.value?.secret == "short-lived-access")

        val failure = runCatching {
            manager.persistAuthorizationResult(
                "Google Cloud",
                GoogleOAuthAuthorizationCodeResult("access-only", 3600, null, null, null)
            )
        }.exceptionOrNull()
        assertTrue(failure is GoogleOAuthCredentialException)
    }

    @Test
    fun revokesBeforeDeletingStoredRefreshToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse(code = 200))
        val id = CredentialId.create()
        val store = MemoryCredentialStore().apply {
            value = CredentialValue(
                CredentialMetadata(
                    id = id,
                    label = "Google Cloud",
                    kind = "oauth-refresh-token",
                    createdAtEpochMillis = 10,
                    updatedAtEpochMillis = 10
                ),
                "refresh-to-revoke"
            )
        }
        try {
            val manager = GoogleOAuthCredentialManager(
                store,
                GoogleOAuthTokenClient(
                    GoogleOAuthClientConfig(
                        clientId = "client-id",
                        revocationEndpoint = server.url("/revoke").toString()
                    ),
                    OkHttpClient()
                )
            )
            assertTrue(manager.revokeAndDelete(id))
            assertTrue(store.value == null)
            assertTrue(server.takeRequest().body?.utf8().orEmpty().contains("token=refresh-to-revoke"))
        } finally {
            server.close()
        }
    }

    private class MemoryCredentialStore : CredentialStore {
        var value: CredentialValue? = null
        private var createdAt = 0L

        override suspend fun put(
            label: String,
            kind: String,
            secret: String,
            expiresAtEpochMillis: Long?,
            id: CredentialId
        ): CredentialMetadata {
            val now = System.currentTimeMillis()
            val metadata = CredentialMetadata(
                id = id,
                label = label,
                kind = kind,
                createdAtEpochMillis = createdAt.takeIf { value?.metadata?.id == id } ?: now,
                updatedAtEpochMillis = now,
                expiresAtEpochMillis = expiresAtEpochMillis
            )
            createdAt = metadata.createdAtEpochMillis
            value = CredentialValue(metadata, secret)
            return metadata
        }

        override suspend fun get(id: CredentialId): CredentialValue =
            value?.takeIf { it.metadata.id == id } ?: throw CredentialException.NotFound(id)

        override suspend fun metadata(): List<CredentialMetadata> = listOfNotNull(value?.metadata)

        override suspend fun delete(id: CredentialId): Boolean {
            if (value?.metadata?.id != id) return false
            value = null
            return true
        }
    }
}
