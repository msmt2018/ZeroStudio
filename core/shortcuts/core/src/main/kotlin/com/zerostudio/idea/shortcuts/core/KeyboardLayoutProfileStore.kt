package com.zerostudio.idea.shortcuts.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface KeyboardLayoutProfileStore {
    val layouts: Flow<List<KeyboardLayoutProfile>>
    val activeLayoutId: Flow<String?>
    suspend fun upsert(profile: KeyboardLayoutProfile)
    suspend fun delete(layoutId: String)
    suspend fun setActive(layoutId: String)
}

@Serializable
private data class KeyboardLayoutDto(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val physicalMappings: List<PhysicalMappingDto> = emptyList(),
    val virtualMappings: List<VirtualMappingDto> = emptyList(),
    val modifierMappings: List<PhysicalModifierMappingDto> = emptyList(),
)
@Serializable
private data class PhysicalMappingDto(val page: Int, val usage: Int, val key: String)
@Serializable
private data class VirtualMappingDto(val characterCode: Int, val key: String)
@Serializable
private data class PhysicalModifierMappingDto(val page: Int, val usage: Int, val modifier: String)

/** Versioned JSON codec for custom hardware and soft-keyboard layout overrides. */
object KeyboardLayoutProfileJsonCodec {
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = false }
    fun export(profile: KeyboardLayoutProfile): String = json.encodeToString(
        KeyboardLayoutDto(
            id = profile.id,
            name = profile.name,
            physicalMappings = profile.physicalMappings.map { (code, key) -> PhysicalMappingDto(code.page, code.usage, key.name) },
            virtualMappings = profile.virtualMappings.map { (character, key) -> VirtualMappingDto(character.code, key.name) },
            modifierMappings = profile.modifierMappings.map { (code, modifier) -> PhysicalModifierMappingDto(code.page, code.usage, modifier.name) },
        ),
    )
    fun import(source: String): KeyboardLayoutProfile {
        require(source.length <= 1_048_576) { "Keyboard layout JSON exceeds the 1 MiB import limit" }
        val dto = json.decodeFromString<KeyboardLayoutDto>(source)
        require(dto.virtualMappings.all { it.characterCode in 0..0xFFFF }) { "Invalid virtual-key character code" }
        require(dto.schemaVersion == 1) { "Unsupported keyboard layout schema version: ${dto.schemaVersion}" }
        require(dto.physicalMappings.size <= 4096 && dto.virtualMappings.size <= 2048 && dto.modifierMappings.size <= 64) { "Keyboard layout exceeds mapping limits" }
        val physical = dto.physicalMappings.associate { PhysicalKeyCode(it.page, it.usage) to ShortcutKey.valueOf(it.key) }
        val virtual = dto.virtualMappings.associate { it.characterCode.toChar() to ShortcutKey.valueOf(it.key) }
        val modifiers = dto.modifierMappings.associate { PhysicalKeyCode(it.page, it.usage) to ShortcutModifier.valueOf(it.modifier) }
        require(physical.size == dto.physicalMappings.size && virtual.size == dto.virtualMappings.size && modifiers.size == dto.modifierMappings.size) {
            "Keyboard layout contains duplicate mapping entries"
        }
        return KeyboardLayoutProfile(dto.id, dto.name, physical, virtual, modifiers)
    }
}

class InMemoryKeyboardLayoutProfileStore(
    initial: Collection<KeyboardLayoutProfile> = emptyList(),
) : KeyboardLayoutProfileStore {
    private val state = MutableStateFlow(initial.associateBy { it.id })
    private val active = MutableStateFlow(initial.firstOrNull()?.id)
    override val activeLayoutId: Flow<String?> = active.asStateFlow()
    override val layouts: Flow<List<KeyboardLayoutProfile>> = state.asStateFlow().map { it.values.sortedBy { layout -> layout.name.lowercase() } }
    override suspend fun upsert(profile: KeyboardLayoutProfile) {
        state.value = state.value + (profile.id to profile)
    }
    override suspend fun delete(layoutId: String) {
        state.value = state.value - layoutId
        if (active.value == layoutId) active.value = null
    }
    override suspend fun setActive(layoutId: String) {
        require(state.value.containsKey(layoutId)) { "Unknown keyboard layout: $layoutId" }
        active.value = layoutId
    }
}
