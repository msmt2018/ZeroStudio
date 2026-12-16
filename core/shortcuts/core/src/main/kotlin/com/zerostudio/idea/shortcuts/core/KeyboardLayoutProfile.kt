package com.zerostudio.idea.shortcuts.core

import java.util.Collections
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** User-defined physical and virtual key translation table. */
class KeyboardLayoutProfile(
    val id: String,
    val name: String,
    physicalMappings: Map<PhysicalKeyCode, ShortcutKey> = emptyMap(),
    virtualMappings: Map<Char, ShortcutKey> = emptyMap(),
    modifierMappings: Map<PhysicalKeyCode, ShortcutModifier> = emptyMap(),
) {
    val physicalMappings: Map<PhysicalKeyCode, ShortcutKey> = Collections.unmodifiableMap(physicalMappings.toMap())
    val virtualMappings: Map<Char, ShortcutKey> = Collections.unmodifiableMap(virtualMappings.toMap())
    val modifierMappings: Map<PhysicalKeyCode, ShortcutModifier> = Collections.unmodifiableMap(modifierMappings.toMap())
    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(physicalMappings.keys.intersect(modifierMappings.keys).isEmpty()) {
            "A physical key usage cannot be mapped as both a logical key and a modifier"
        }
    }
    fun physicalLayout(): PhysicalKeyboardLayout = object : PhysicalKeyboardLayout {
        override val id: String = this@KeyboardLayoutProfile.id
        override fun resolve(code: PhysicalKeyCode): ShortcutKey? = physicalMappings[code]
        override fun resolveModifier(code: PhysicalKeyCode): ShortcutModifier? = modifierMappings[code]
    }
    fun virtualMapper(): VirtualKeyboardMapper = object : VirtualKeyboardMapper {
        override fun mapTextShortcut(character: Char, modifiers: Set<ShortcutModifier>): ShortcutStroke? =
            virtualMappings[character]?.let { ShortcutStroke(it, modifiers) }
    }
}

class KeyboardLayoutSnapshot internal constructor(
    val revision: Long,
    layouts: Collection<KeyboardLayoutProfile>,
) {
    val layouts: List<KeyboardLayoutProfile> = Collections.unmodifiableList(layouts.toList())
    fun find(id: String): KeyboardLayoutProfile? = layouts.firstOrNull { it.id == id }
}

class KeyboardLayoutRegistry {
    private val lock = ReentrantReadWriteLock()
    private val layouts = LinkedHashMap<String, KeyboardLayoutProfile>()
    private var revision = 0L

    fun register(profile: KeyboardLayoutProfile): Boolean = lock.write {
        if (layouts[profile.id] == profile) return@write false
        layouts[profile.id] = profile
        revision++
        true
    }

    fun unregister(id: String): Boolean = lock.write {
        if (layouts.remove(id) == null) return@write false
        revision++
        true
    }

    fun snapshot(): KeyboardLayoutSnapshot = lock.read {
        KeyboardLayoutSnapshot(revision, layouts.values.toList())
    }
}
