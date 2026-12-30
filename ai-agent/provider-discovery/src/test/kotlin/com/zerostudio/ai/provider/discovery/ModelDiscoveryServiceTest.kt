package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.CapabilityEvidence
import com.zerostudio.ai.provider.api.ModelCapabilities
import com.zerostudio.ai.provider.api.ModelDiscoveryAdapter
import com.zerostudio.ai.provider.api.ModelDiscoveryPage
import com.zerostudio.ai.provider.api.ModelKey
import com.zerostudio.ai.provider.api.ModelModality
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderModel
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.api.ProviderEndpoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDiscoveryServiceTest {
    private val provider = ProviderProfile(
        id = ProviderId("test-provider"),
        name = "Test Provider",
        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
        endpoint = ProviderEndpoint("https://example.test/v1")
    )
    private val credentials = ProviderCredentialResolver { null }

    @Test
    fun successfulSyncMergesPagesAndPreservesUserOverrides() = runBlocking {
        val store = InMemoryProviderModelCatalogStore()
        val original = model("model-a", "My custom display name").copy(
            overriddenFields = setOf("displayName"),
            favorite = true
        )
        store.commitDiscovered(provider.id, listOf(original, model("removed-model")), 10L)

        val adapter = PagedAdapter(
            listOf(
                ModelDiscoveryPage(listOf(model("model-a", "Upstream name"), model("model-b")), "page-2", true),
                ModelDiscoveryPage(listOf(model("model-b", "Model B updated")))
            )
        )
        val service = ModelDiscoveryService(setOf(adapter), credentials, store, clock = { 20L })

        val report = service.synchronize(provider)
        val catalog = store.read(provider.id)!!

        assertEquals(2, report.discoveredCount)
        assertEquals(1, report.addedCount)
        assertEquals(1, report.updatedCount)
        assertEquals("My custom display name", catalog.models.first { it.modelId == "model-a" }.displayName)
        assertTrue(catalog.models.first { it.modelId == "model-a" }.favorite)
        assertFalse(catalog.models.first { it.modelId == "removed-model" }.enabled)
        assertEquals("stale", catalog.models.first { it.modelId == "removed-model" }.source)
        assertEquals(20L, catalog.lastSuccessfulSyncEpochMillis)
    }

    @Test
    fun failedDiscoveryDoesNotReplacePreviouslyCommittedCatalog() = runBlocking {
        val store = InMemoryProviderModelCatalogStore()
        store.commitDiscovered(provider.id, listOf(model("existing")), 10L)
        val failing = object : ModelDiscoveryAdapter {
            override val protocol = ProviderProtocol.OPENAI_COMPATIBLE
            override suspend fun discover(
                provider: ProviderProfile,
                credentials: ProviderCredentialResolver,
                cursor: String?
            ): ModelDiscoveryPage {
                throw IllegalStateException("upstream unavailable")
            }
        }
        val service = ModelDiscoveryService(setOf(failing), credentials, store)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.synchronize(provider) }
        }
        val catalog = store.read(provider.id)!!
        assertEquals(listOf("existing"), catalog.models.map { it.modelId })
        assertEquals(10L, catalog.lastSuccessfulSyncEpochMillis)
    }

    @Test
    fun emptyUpstreamCatalogCannotEraseExistingModels() = runBlocking {
        val store = InMemoryProviderModelCatalogStore()
        store.commitDiscovered(provider.id, listOf(model("existing")), 10L)
        val empty = PagedAdapter(listOf(ModelDiscoveryPage(emptyList())))
        val service = ModelDiscoveryService(setOf(empty), credentials, store)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.synchronize(provider) }
        }
        assertEquals(listOf("existing"), store.read(provider.id)!!.models.map { it.modelId })
    }

    @Test
    fun repeatedPaginationCursorIsRejected() {
        runBlocking {
            val adapter = PagedAdapter(
                listOf(
                    ModelDiscoveryPage(listOf(model("one")), "repeat", true),
                    ModelDiscoveryPage(listOf(model("two")), "repeat", true)
                )
            )
            val service = ModelDiscoveryService(setOf(adapter), credentials, InMemoryProviderModelCatalogStore())

            assertThrows(IllegalStateException::class.java) {
                runBlocking { service.synchronize(provider) }
            }
        }
    }

    private fun model(id: String, displayName: String = id) = ProviderModel(
        key = ModelKey("${provider.id.value}::$id"),
        providerId = provider.id,
        modelId = id,
        displayName = displayName,
        capabilities = ModelCapabilities(
            inputModalities = setOf(ModelModality.TEXT),
            outputModalities = setOf(ModelModality.TEXT),
            evidence = CapabilityEvidence.UNKNOWN
        )
    )

    private class PagedAdapter(
        private val pages: List<ModelDiscoveryPage>
    ) : ModelDiscoveryAdapter {
        override val protocol = ProviderProtocol.OPENAI_COMPATIBLE
        private var index = 0

        override suspend fun discover(
            provider: ProviderProfile,
            credentials: ProviderCredentialResolver,
            cursor: String?
        ): ModelDiscoveryPage = pages[index++]
    }
}
