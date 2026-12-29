package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.ModelDiscoveryAdapter
import com.zerostudio.ai.provider.api.ModelSyncReport
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderModel
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

data class ProviderModelCatalog(
    val providerId: ProviderId,
    val models: List<ProviderModel>,
    val lastSuccessfulSyncEpochMillis: Long? = null,
    val lastFailure: String? = null
)

interface ProviderModelCatalogStore {
    suspend fun read(providerId: ProviderId): ProviderModelCatalog?

    /**
     * Implementations must replace a provider's catalog atomically. This method is called
     * only after every discovery page has been fetched and validated successfully.
     */
    suspend fun commitDiscovered(
        providerId: ProviderId,
        discovered: List<ProviderModel>,
        completedAtEpochMillis: Long
    ): ProviderModelCatalog
}

class InMemoryProviderModelCatalogStore : ProviderModelCatalogStore {
    private val lock = Mutex()
    private val catalogs = mutableMapOf<ProviderId, ProviderModelCatalog>()

    override suspend fun read(providerId: ProviderId): ProviderModelCatalog? =
        lock.withLock { catalogs[providerId] }

    override suspend fun commitDiscovered(
        providerId: ProviderId,
        discovered: List<ProviderModel>,
        completedAtEpochMillis: Long
    ): ProviderModelCatalog = lock.withLock {
        val previous = catalogs[providerId]
        val previousById = previous?.models?.associateBy { it.modelId }.orEmpty()
        val discoveredById = discovered.associateBy { it.modelId }

        val merged = discoveredById.map { (modelId, fresh) ->
            val old = previousById[modelId]
            if (old == null) fresh else mergePreservingOverrides(old, fresh)
        }.toMutableList()

        previousById.forEach { (modelId, old) ->
            if (modelId !in discoveredById && old.isUserDefined) {
                merged += old
            } else if (modelId !in discoveredById && !old.isUserDefined) {
                merged += old.copy(enabled = false, source = "stale")
            }
        }

        ProviderModelCatalog(
            providerId = providerId,
            models = merged.distinctBy { it.modelId },
            lastSuccessfulSyncEpochMillis = completedAtEpochMillis,
            lastFailure = null
        ).also { catalogs[providerId] = it }
    }

    private fun mergePreservingOverrides(
        old: ProviderModel,
        fresh: ProviderModel
    ): ProviderModel = fresh.copy(
        displayName = if ("displayName" in old.overriddenFields) old.displayName else fresh.displayName,
        kind = if ("kind" in old.overriddenFields) old.kind else fresh.kind,
        capabilities = if ("capabilities" in old.overriddenFields) old.capabilities else fresh.capabilities,
        limits = if ("limits" in old.overriddenFields) old.limits else fresh.limits,
        enabled = old.enabled,
        favorite = old.favorite,
        isUserDefined = old.isUserDefined,
        overriddenFields = old.overriddenFields,
        source = if (old.isUserDefined) old.source else fresh.source
    )
}

class ModelDiscoveryService(
    adapters: Set<ModelDiscoveryAdapter>,
    private val credentials: ProviderCredentialResolver,
    private val store: ProviderModelCatalogStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxPages: Int = 100
) {
    private val adaptersByProtocol = adapters.associateBy { it.protocol }
    private val providerLocks = ConcurrentHashMap<ProviderId, Mutex>()

    init {
        require(maxPages in 1..1_000)
        require(adaptersByProtocol.size == adapters.size) {
            "Only one model discovery adapter may be registered per protocol"
        }
    }

    suspend fun synchronize(provider: ProviderProfile): ModelSyncReport {
        require(provider.enabled) { "Provider ${provider.id.value} is disabled" }
        val adapter = adaptersByProtocol[provider.protocol]
            ?: throw IllegalArgumentException("No discovery adapter for ${provider.protocol}")
        return providerLocks.computeIfAbsent(provider.id) { Mutex() }.withLock {
            val discovered = discoverAll(provider, adapter)
            val completedAt = clock()
            val previous = store.read(provider.id)
            check(discovered.isNotEmpty() || previous?.models.isNullOrEmpty()) {
                "Refusing to replace a non-empty model catalog with an empty provider response"
            }
            val previousById = previous?.models?.associateBy { it.modelId }.orEmpty()
            val committed = store.commitDiscovered(provider.id, discovered, completedAt)
            val discoveredIds = discovered.mapTo(mutableSetOf()) { it.modelId }
            val added = discovered.count { it.modelId !in previousById }
            val updated = discovered.count { it.modelId in previousById }
            val preservedCustom = committed.models.count {
                it.isUserDefined && it.modelId !in discoveredIds
            }
            ModelSyncReport(
                providerId = provider.id,
                discoveredCount = discovered.size,
                addedCount = added,
                updatedCount = updated,
                preservedCustomCount = preservedCustom,
                completedAtEpochMillis = completedAt
            )
        }
    }

    private suspend fun discoverAll(
        provider: ProviderProfile,
        adapter: ModelDiscoveryAdapter
    ): List<ProviderModel> {
        val all = LinkedHashMap<String, ProviderModel>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        var pageCount = 0

        do {
            check(pageCount < maxPages) {
                "Provider model discovery exceeded the $maxPages page safety limit"
            }
            val page = adapter.discover(provider, credentials, cursor)
            page.models.forEach { model ->
                require(model.providerId == provider.id) {
                    "Discovery adapter returned a model for another provider"
                }
                all[model.modelId] = model
            }
            pageCount += 1
            cursor = if (page.hasMore) {
                val next = page.nextCursor
                    ?: error("Provider pagination omitted its next cursor")
                check(seenCursors.add(next)) {
                    "Provider repeated pagination cursor '$next'"
                }
                next
            } else {
                null
            }
        } while (cursor != null)

        return all.values.toList()
    }
}

fun defaultModelDiscoveryAdapters(
    client: okhttp3.OkHttpClient
): Set<ModelDiscoveryAdapter> = setOf(
    OpenAiModelsAdapter(client),
    OpenAiChatCompletionsModelsAdapter(client),
    OpenAiResponsesModelsAdapter(client),
    AnthropicModelsAdapter(client),
    GeminiModelsAdapter(client),
    VertexAiGeminiModelsAdapter(client),
    OllamaModelsAdapter(client)
)
