package com.zerostudio.idea.shortcuts.core

enum class ShortcutConflictKind { EXACT, PREFIX_SHADOW }

data class ShortcutConflictReport(
    val firstCommandId: ShortcutCommandId,
    val secondCommandId: ShortcutCommandId,
    val first: Shortcut,
    val second: Shortcut,
    val kind: ShortcutConflictKind,
    val shorterBindingIsDeferred: Boolean,
)

class ShortcutConflictDetector {
    fun detect(bindings: Collection<Pair<ShortcutCommandId, Shortcut>>): List<ShortcutConflictReport> {
        val entries = bindings.toList()
        val reports = ArrayList<ShortcutConflictReport>()
        for (i in entries.indices) {
            val (firstId, first) = entries[i]
            for (j in i + 1 until entries.size) {
                val (secondId, second) = entries[j]
                if (!first.scope.overlaps(second.scope)) continue
                when {
                    first.strokes == second.strokes -> reports += ShortcutConflictReport(
                        firstId, secondId, first, second, ShortcutConflictKind.EXACT, false,
                    )
                    first.isPrefixOf(second) || second.isPrefixOf(first) -> reports += ShortcutConflictReport(
                        firstId, secondId, first, second, ShortcutConflictKind.PREFIX_SHADOW, true,
                    )
                }
            }
        }
        return reports
    }

    fun detectAgainst(
        commandId: ShortcutCommandId,
        shortcut: Shortcut,
        existing: Collection<ShortcutBinding>,
    ): List<ShortcutConflictReport> = existing.mapNotNull { binding ->
        if (!shortcut.scope.overlaps(binding.shortcut.scope)) return@mapNotNull null
        when {
            shortcut.isPrefixOf(binding.shortcut) -> ShortcutConflictReport(
                commandId, binding.commandId, shortcut, binding.shortcut, ShortcutConflictKind.PREFIX_SHADOW, true,
            )
            binding.shortcut.isPrefixOf(shortcut) -> ShortcutConflictReport(
                binding.commandId, commandId, binding.shortcut, shortcut, ShortcutConflictKind.PREFIX_SHADOW, true,
            )
            else -> null
        }
    }

    fun detect(snapshot: ShortcutRegistrySnapshot): List<ShortcutConflictReport> =
        detect(snapshot.bindings.map { it.commandId to it.shortcut })
}
