package com.zerostudio.ai.credential.google

import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

class GoogleAdcAccessTokenSourceTest {
    @Test
    fun loadsAndCachesAdcCredentialsForSameScopeSet() = runBlocking {
        val loads = AtomicInteger()
        val source = GoogleAdcAccessTokenSource(
            GoogleAdcCredentialsFactory {
                loads.incrementAndGet()
                GoogleCredentials.create(
                    AccessToken("adc-access-token", Date(System.currentTimeMillis() + 3_600_000L))
                )
            }
        )

        assertEquals("adc-access-token", source.accessToken(setOf("scope-b", "scope-a")))
        assertEquals("adc-access-token", source.accessToken(setOf("scope-a", "scope-b")))
        assertEquals(1, loads.get())
    }

    @Test
    fun invalidationForcesAdcReload() = runBlocking {
        val loads = AtomicInteger()
        val source = GoogleAdcAccessTokenSource(
            GoogleAdcCredentialsFactory {
                val generation = loads.incrementAndGet()
                GoogleCredentials.create(
                    AccessToken("adc-token-" + generation, Date(System.currentTimeMillis() + 3_600_000L))
                )
            }
        )

        assertEquals("adc-token-1", source.accessToken(setOf("scope")))
        source.invalidate()
        assertEquals("adc-token-2", source.accessToken(setOf("scope")))
        assertEquals(2, loads.get())
    }

    @Test
    fun rejectsEmptyScopeSetBeforeCredentialDiscovery() = runBlocking {
        val loads = AtomicInteger()
        val source = GoogleAdcAccessTokenSource(
            GoogleAdcCredentialsFactory {
                loads.incrementAndGet()
                GoogleCredentials.create(
                    AccessToken("adc-access-token", Date(System.currentTimeMillis() + 3_600_000L))
                )
            }
        )
        val failure = runCatching { source.accessToken(emptySet()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, loads.get())
    }
}
