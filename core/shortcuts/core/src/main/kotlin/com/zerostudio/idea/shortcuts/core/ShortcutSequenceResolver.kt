package com.zerostudio.idea.shortcuts.core

import java.util.Collections

sealed interface ShortcutSequenceMatch {
    data object NoMatch : ShortcutSequenceMatch
    class Prefix internal constructor(candidates: Collection<ShortcutBinding>) : ShortcutSequenceMatch {
        val candidates = Collections.unmodifiableList(candidates.toList())
    }
    data class Complete(val binding: ShortcutBinding) : ShortcutSequenceMatch
    class Deferred internal constructor(val fallback: ShortcutBinding, continuations: Collection<ShortcutBinding>) : ShortcutSequenceMatch {
        val continuations = Collections.unmodifiableList(continuations.toList())
    }
    class Conflict internal constructor(bindings: Collection<ShortcutBinding>) : ShortcutSequenceMatch {
        val bindings = Collections.unmodifiableList(bindings.toList())
    }
}

class ShortcutSequenceResolver {
    fun resolve(snapshot: ShortcutRegistrySnapshot, strokes: List<ShortcutStroke>, activeScope: ShortcutScope): ShortcutSequenceMatch {
        if (strokes.isEmpty() || strokes.size > 4) return ShortcutSequenceMatch.NoMatch
        val matching = snapshot.bindings.asSequence()
            .filter { it.shortcut.scope.contains(activeScope) && it.shortcut.strokes.size >= strokes.size &&
                it.shortcut.strokes.take(strokes.size) == strokes }
            .sortedWith(compareByDescending<ShortcutBinding> { generateSequence(it.shortcut.scope) { s -> s.parent }.count() }
                .thenByDescending { it.shortcut.priority }.thenBy { it.commandId.value }.thenBy { it.registrationId })
            .toList()
        if (matching.isEmpty()) return ShortcutSequenceMatch.NoMatch
        val exact = matching.filter { it.shortcut.strokes.size == strokes.size }
        val continuations = matching.filter { it.shortcut.strokes.size > strokes.size }
        return when {
            exact.size > 1 -> ShortcutSequenceMatch.Conflict(exact)
            exact.size == 1 && continuations.isNotEmpty() -> ShortcutSequenceMatch.Deferred(exact.single(), continuations)
            exact.size == 1 -> ShortcutSequenceMatch.Complete(exact.single())
            else -> ShortcutSequenceMatch.Prefix(continuations)
        }
    }
}
