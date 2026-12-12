package com.zerostudio.idea.actions.core.shortcut

import java.util.Collections

/**
 * Resolves a partially or fully entered shortcut sequence against one immutable registry snapshot.
 *
 * This is the platform-neutral matching stage used by keyboard hosts. It deliberately does not
 * consume key events, schedule timers, retain focus owners, or dispatch actions. The host owns
 * those concerns and must keep the supplied snapshot revision stable for one pending sequence.
 */
sealed interface ShortcutSequenceMatch {
    /** No registered binding accepts the supplied sequence in the active scope. */
    data object NoMatch : ShortcutSequenceMatch

    /**
     * The entered sequence is a strict prefix of one or more registered shortcuts.
     * Candidates are ordered by scope specificity, priority, action ID and registration ID.
     */
    class Prefix internal constructor(candidates: Collection<ShortcutBinding>) : ShortcutSequenceMatch {
        val candidates: List<ShortcutBinding> = Collections.unmodifiableList(candidates.toList())
    }

    /** The entered sequence identifies exactly one action and has no longer continuation. */
    data class Complete(val binding: ShortcutBinding) : ShortcutSequenceMatch

    /**
     * The entered sequence is both a complete shortcut and a prefix of longer shortcuts.
     *
     * The host must defer [fallback] until its chord timeout expires. If another stroke arrives
     * before that deadline, it should resolve the extended sequence and discard the fallback.
     */
    class Deferred internal constructor(
        val fallback: ShortcutBinding,
        continuations: Collection<ShortcutBinding>,
    ) : ShortcutSequenceMatch {
        val continuations: List<ShortcutBinding> =
            Collections.unmodifiableList(continuations.toList())
    }

    /**
     * More than one exact binding is visible in the same active scope.
     *
     * A correctly maintained ShortcutRegistry prevents this state. It is returned rather than
     * choosing an arbitrary action if a malformed or externally assembled snapshot is supplied.
     */
    class Conflict internal constructor(bindings: Collection<ShortcutBinding>) : ShortcutSequenceMatch {
        val bindings: List<ShortcutBinding> = Collections.unmodifiableList(bindings.toList())
    }
}

/**
 * Deterministic prefix-aware resolver for one-to-four-stroke shortcuts.
 *
 * A snapshot is supplied per resolution so hosts can invalidate an in-progress chord whenever
 * registration changes. Scope ancestry is honored: global and ancestor bindings are visible in a
 * descendant scope, while sibling project/editor/component bindings remain isolated.
 */
class ShortcutSequenceResolver {

    fun resolve(
        snapshot: ShortcutRegistrySnapshot,
        strokes: List<ShortcutStroke>,
        activeScope: ShortcutScope,
    ): ShortcutSequenceMatch {
        if (strokes.isEmpty() || strokes.size > MAX_SEQUENCE_LENGTH) {
            return ShortcutSequenceMatch.NoMatch
        }

        val sequence = strokes.toList()
        val matching = snapshot.bindings.asSequence()
            .filter { binding ->
                binding.shortcut.scope.contains(activeScope) &&
                    binding.shortcut.strokes.size >= sequence.size &&
                    binding.shortcut.strokes.subList(0, sequence.size) == sequence
            }
            .sortedWith(bindingOrder)
            .toList()

        if (matching.isEmpty()) return ShortcutSequenceMatch.NoMatch

        val exact = matching.filter { it.shortcut.strokes.size == sequence.size }
        val continuations = matching.filter { it.shortcut.strokes.size > sequence.size }

        return when {
            exact.size > 1 -> ShortcutSequenceMatch.Conflict(exact)
            exact.size == 1 && continuations.isNotEmpty() ->
                ShortcutSequenceMatch.Deferred(exact.single(), continuations)
            exact.size == 1 -> ShortcutSequenceMatch.Complete(exact.single())
            continuations.isNotEmpty() -> ShortcutSequenceMatch.Prefix(continuations)
            else -> ShortcutSequenceMatch.NoMatch
        }
    }

    private companion object {
        const val MAX_SEQUENCE_LENGTH = 4

        val bindingOrder =
            compareByDescending<ShortcutBinding> { scopeDepth(it.shortcut.scope) }
                .thenByDescending { it.shortcut.priority }
                .thenBy { it.actionId.value }
                .thenBy { it.registrationId }

        fun scopeDepth(scope: ShortcutScope): Int =
            generateSequence(scope) { it.parent }.count()
    }
}
