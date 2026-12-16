package com.zerostudio.idea.shortcuts.core

/** Resolves preset inheritance and user overrides with cycle/missing-parent validation. */
object KeymapProfileResolver {
    fun resolve(profileId: String, profiles: Collection<KeymapProfile>): KeymapProfile {
        val byId = profiles.associateBy { it.id }
        require(byId.size == profiles.size) { "Duplicate keymap profile ids" }
        val visiting = LinkedHashSet<String>()

        fun visit(id: String): LinkedHashMap<ShortcutCommandId, List<Shortcut>> {
            require(visiting.add(id)) { "Keymap profile inheritance cycle: ${(visiting + id).joinToString(" -> ")}" }
            val profile = requireNotNull(byId[id]) { "Unknown keymap profile: $id" }
            val resolved = profile.parentProfileId?.let { parentId -> visit(parentId) } ?: LinkedHashMap()
            profile.bindings.forEach { resolved[it.commandId] = it.shortcuts }
            visiting.remove(id)
            return resolved
        }

        val selected = requireNotNull(byId[profileId]) { "Unknown keymap profile: $profileId" }
        val resolved = visit(profileId)
        return selected.copy(bindings = resolved.map { (id, shortcuts) -> KeymapBinding(id, shortcuts) })
    }

    fun detectConflicts(profileId: String, profiles: Collection<KeymapProfile>): List<ShortcutConflictReport> {
        val resolved = resolve(profileId, profiles)
        return ShortcutConflictDetector().detect(
            resolved.bindings.flatMap { binding -> binding.shortcuts.map { binding.commandId to it } },
        )
    }
}
