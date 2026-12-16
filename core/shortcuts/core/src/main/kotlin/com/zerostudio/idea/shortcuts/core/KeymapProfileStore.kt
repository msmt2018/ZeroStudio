package com.zerostudio.idea.shortcuts.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

interface KeymapProfileStore {
    val profiles: Flow<List<KeymapProfile>>
    val activeProfileId: Flow<String?>
    suspend fun upsert(profile: KeymapProfile)
    suspend fun delete(profileId: String)
    suspend fun setActive(profileId: String)
}

class InMemoryKeymapProfileStore(
    initial: Collection<KeymapProfile> = KeymapProfiles.builtIns,
) : KeymapProfileStore {
    private val state = MutableStateFlow(initial.associateBy { it.id })
    private val active = MutableStateFlow(initial.firstOrNull()?.id)
    override val profiles: Flow<List<KeymapProfile>> = state.asStateFlow().map {
        it.values.sortedBy { profile -> profile.name.lowercase() }
    }
    override val activeProfileId: Flow<String?> = active.asStateFlow()

    override suspend fun upsert(profile: KeymapProfile) {
        state.value = state.value + (profile.id to profile)
    }

    override suspend fun delete(profileId: String) {
        require(KeymapProfiles.builtIns.none { it.id == profileId }) { "Built-in keymap profiles cannot be deleted" }
        require(state.value.values.none { it.parentProfileId == profileId }) { "Cannot delete a profile with dependent profiles" }
        state.value = state.value - profileId
        if (active.value == profileId) active.value = null
    }

    override suspend fun setActive(profileId: String) {
        require(state.value.containsKey(profileId)) { "Unknown keymap profile: $profileId" }
        active.value = profileId
    }
}
