package com.zerostudio.idea.shortcuts.android

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.zerostudio.idea.shortcuts.core.KeymapProfile
import com.zerostudio.idea.shortcuts.core.KeymapProfileJsonCodec
import com.zerostudio.idea.shortcuts.core.KeymapProfiles
import com.zerostudio.idea.shortcuts.core.KeymapProfileStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Durable Preferences DataStore implementation. The host owns DataStore creation and file policy. */
class DataStoreKeymapProfileStore(
    private val dataStore: DataStore<Preferences>,
) : KeymapProfileStore {
    private val json = Json { ignoreUnknownKeys = false }
    override val profiles: Flow<List<KeymapProfile>> = dataStore.data.map { preferences ->
        val encoded = preferences[PROFILES_KEY] ?: return@map KeymapProfiles.builtIns
        json.decodeFromString<List<String>>(encoded).map { encodedProfile -> KeymapProfileJsonCodec.import(encodedProfile) }
    }
    override val activeProfileId: Flow<String?> = dataStore.data.map { it[ACTIVE_PROFILE_KEY] ?: KeymapProfiles.DEFAULT.id }

    override suspend fun upsert(profile: KeymapProfile) {
        dataStore.edit { preferences ->
            val current = preferences[PROFILES_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?.map { encodedProfile -> KeymapProfileJsonCodec.import(encodedProfile) }.orEmpty().ifEmpty { KeymapProfiles.builtIns }
            val updated = current.filterNot { it.id == profile.id } + profile
            preferences[PROFILES_KEY] = json.encodeToString(updated.map { profile -> KeymapProfileJsonCodec.export(profile) })
        }
    }

    override suspend fun delete(profileId: String) {
        require(KeymapProfiles.builtIns.none { it.id == profileId }) { "Built-in keymap profiles cannot be deleted" }
        dataStore.edit { preferences ->
            val current = preferences[PROFILES_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?.map { encodedProfile -> KeymapProfileJsonCodec.import(encodedProfile) }.orEmpty().ifEmpty { KeymapProfiles.builtIns }
            require(current.none { it.parentProfileId == profileId }) { "Cannot delete a profile with dependent profiles" }
            preferences[PROFILES_KEY] = json.encodeToString(current.filterNot { it.id == profileId }.map { profile -> KeymapProfileJsonCodec.export(profile) })
            if (preferences[ACTIVE_PROFILE_KEY] == profileId) preferences.remove(ACTIVE_PROFILE_KEY)
        }
    }

    override suspend fun setActive(profileId: String) {
        dataStore.edit { preferences ->
            val current = preferences[PROFILES_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?.map { encodedProfile -> KeymapProfileJsonCodec.import(encodedProfile) }.orEmpty().ifEmpty { KeymapProfiles.builtIns }
            require(current.any { it.id == profileId }) { "Unknown keymap profile: $profileId" }
            preferences[ACTIVE_PROFILE_KEY] = profileId
        }
    }

    private companion object {
        val PROFILES_KEY = stringPreferencesKey("shortcut_keymap_profiles_v1")
        val ACTIVE_PROFILE_KEY = stringPreferencesKey("shortcut_keymap_active_profile")
    }
}
