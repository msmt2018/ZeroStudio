package com.zerostudio.ai.credential.google

import com.google.auth.oauth2.GoogleCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

fun interface GoogleAdcCredentialsFactory {
    @Throws(IOException::class)
    fun loadApplicationDefault(): GoogleCredentials
}

/**
 * Host-JVM Application Default Credentials source. Uses Google's maintained Auth
 * Library for ADC search, service-account and external-account credential configuration,
 * workload identity federation and token refresh. This is not an Android login provider.
 */
class GoogleAdcAccessTokenSource(
    private val factory: GoogleAdcCredentialsFactory = GoogleAdcCredentialsFactory {
        GoogleCredentials.getApplicationDefault()
    }
) {
    private val mutex = Mutex()
    private var credentials: GoogleCredentials? = null
    private var configuredScopes: Set<String> = emptySet()

    suspend fun accessToken(scopes: Set<String>): String = withContext(Dispatchers.IO) {
        require(scopes.isNotEmpty() && scopes.none(String::isBlank))
        mutex.withLock {
            val normalizedScopes = scopes.toSortedSet()
            if (credentials == null || configuredScopes != normalizedScopes) {
                val applicationCredentials = factory.loadApplicationDefault()
                credentials = applicationCredentials.createScoped(normalizedScopes)
                configuredScopes = normalizedScopes
            }
            val current = credentials ?: throw IOException("Google ADC credentials are unavailable")
            current.refreshIfExpired()
            current.accessToken?.tokenValue?.takeIf(String::isNotBlank)
                ?: throw IOException("Google ADC did not produce an access token")
        }
    }

    suspend fun invalidate() = mutex.withLock {
        credentials = null
        configuredScopes = emptySet()
    }
}
