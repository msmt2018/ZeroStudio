package com.zerostudio.ai.credential.google

import com.zerostudio.ai.credential.CredentialId
import com.zerostudio.ai.credential.CredentialMetadata
import com.zerostudio.ai.credential.CredentialStore
import com.zerostudio.ai.credential.RefreshingCredentialResolver
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import java.io.IOException

class GoogleOAuthCredentialException(message: String) : IOException(message)

/**
 * Connects completed Google authorization to encrypted credential persistence and
 * the provider credential resolver. Only the long-lived refresh token is persisted.
 */
class GoogleOAuthCredentialManager(
    private val store: CredentialStore,
    private val tokenClient: GoogleOAuthTokenClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refreshSkewMillis: Long = 60_000L
) {
    init {
        require(refreshSkewMillis >= 0)
    }

    suspend fun persistAuthorizationResult(
        label: String,
        result: GoogleOAuthAuthorizationCodeResult
    ): CredentialMetadata {
        val refreshToken = result.refreshToken
            ?.takeIf(String::isNotBlank)
            ?: throw GoogleOAuthCredentialException(
                "Google did not return a refresh token. Re-authorize with offline access and user consent."
            )
        return store.put(
            label = label,
            kind = OAUTH_REFRESH_TOKEN_KIND,
            secret = refreshToken
        )
    }

    fun providerCredentialResolver(): ProviderCredentialResolver =
        RefreshingCredentialResolver(
            store = store,
            refresher = tokenClient,
            clock = clock,
            refreshSkewMillis = refreshSkewMillis
        )

    /**
     * Revokes the stored refresh token first, then deletes its encrypted record.
     * If revocation fails, the record remains available for a retry.
     */
    suspend fun revokeAndDelete(id: CredentialId): Boolean {
        val value = store.get(id)
        require(value.metadata.kind == OAUTH_REFRESH_TOKEN_KIND) {
            "Credential is not a Google OAuth refresh token"
        }
        tokenClient.revokeToken(value.secret)
        return store.delete(id)
    }

    private companion object {
        const val OAUTH_REFRESH_TOKEN_KIND = "oauth-refresh-token"
    }
}
