package com.zerostudio.idea.shortcuts.android

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.zerostudio.idea.shortcuts.core.KeyboardLayoutProfile
import com.zerostudio.idea.shortcuts.core.KeyboardLayoutProfileJsonCodec
import com.zerostudio.idea.shortcuts.core.KeyboardLayoutProfileStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Durable custom keyboard-layout storage backed by the host-owned Preferences DataStore. */
class DataStoreKeyboardLayoutProfileStore(
    private val dataStore: DataStore<Preferences>,
) : KeyboardLayoutProfileStore {
    private val json = Json { ignoreUnknownKeys = false }
    override val activeLayoutId: Flow<String?> = dataStore.data.map { it[ACTIVE_LAYOUT_KEY] }\n    override val layouts: Flow<List<KeyboardLayoutProfile>> = dataStore.data.map { preferences ->
        preferences[LAYOUTS_KEY]?.let { encoded ->
            json.decodeFromString<List<String>>(encoded).map { encodedLayout -> KeyboardLayoutProfileJsonCodec.import(encodedLayout) }
        }.orEmpty()
    }

    override suspend fun upsert(profile: KeyboardLayoutProfile) {
        dataStore.edit { preferences ->
            val current = preferences[LAYOUTS_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?.map { encodedLayout -> KeyboardLayoutProfileJsonCodec.import(encodedLayout) }.orEmpty()
            val updated = current.filterNot { it.id == profile.id } + profile
            preferences[LAYOUTS_KEY] = json.encodeToString(updated.map { profile -> KeyboardLayoutProfileJsonCodec.export(profile) })
        }
    }

    override suspend fun delete(layoutId: String) {
        dataStore.edit { preferences ->
            val current = preferences[LAYOUTS_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?.map { encodedLayout -> KeyboardLayoutProfileJsonCodec.import(encodedLayout) }.orEmpty()
            preferences[LAYOUTS_KEY] = json.encodeToString(current.filterNot { it.id == layoutId }.map { profile -> KeyboardLayoutProfileJsonCodec.export(profile) })
            if (preferences[ACTIVE_LAYOUT_KEY] == layoutId) preferences.remove(ACTIVE_LAYOUT_KEY)
        }
    }

    override suspend fun setActive(layoutId: String) {
        dataStore.edit { preferences ->
            val current = preferences[LAYOUTS_KEY]?.let { json.decodeFromString<List<String>>(it) }\n                ?.map { encodedLayout -> KeyboardLayoutProfileJsonCodec.import(encodedLayout) }.orEmpty()
            require(current.any { it.id == layoutId }) { "Unknown keyboard layout: $layoutId" }
            preferences[ACTIVE_LAYOUT_KEY] = layoutId
        }
    }

    private companion object {
        val LAYOUTS_KEY = stringPreferencesKey("shortcut_keyboard_layouts_v1")
        val ACTIVE_LAYOUT_KEY = stringPreferencesKey("shortcut_keyboard_active_layout")
    }
}
