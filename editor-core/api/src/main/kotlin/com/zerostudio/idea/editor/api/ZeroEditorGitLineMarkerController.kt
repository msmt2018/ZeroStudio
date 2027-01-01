package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.lang.styling.ExtraStylesProvider
import io.github.rosemoe.sora.lang.styling.line.LineAnchorStyle
import io.github.rosemoe.sora.lang.styling.line.LineGutterBackground
import io.github.rosemoe.sora.widget.CodeEditor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Renders host-computed Git line changes in Sora's native gutter styling pipeline.
 *
 * Git repository discovery, diff calculation and document identity remain host responsibilities.
 * The controller accepts only a line-indexed snapshot and never starts Git work or reads files.
 */
class ZeroEditorGitLineMarkerController(
    private val editor: CodeEditor,
) : ExtraStylesProvider, AutoCloseable {

    private val closed = AtomicBoolean(false)

    @Volatile
    private var changes: Map<Int, ZeroEditorGitLineChange> = emptyMap()

    @Volatile
    var isEnabled: Boolean = true
        set(value) {
            if (closed.get() || field == value) return
            field = value
            invalidateOnEditor()
        }

    init {
        editor.registerExtraStylesProvider(this)
    }

    val size: Int
        get() = changes.size

    fun changeAt(line: Int): ZeroEditorGitLineChange? = changes[line]

    fun snapshot(): Map<Int, ZeroEditorGitLineChange> = changes.toMap()

    /**
     * Replaces the complete Git diff snapshot.
     *
     * Out-of-document line numbers are discarded. Call again after the host computes a diff for
     * the latest document revision; the controller intentionally does not infer Git line mapping
     * from individual keystrokes.
     */
    fun setChanges(snapshot: Map<Int, ZeroEditorGitLineChange>): Boolean {
        check(!closed.get()) { "Git line marker controller has been closed" }
        val normalized = ZeroEditorGitLineMarkerMapper.normalize(snapshot, editor.text.lineCount)
        if (changes == normalized) return false
        changes = normalized
        invalidateOnEditor()
        return true
    }

    fun clear(): Boolean {
        check(!closed.get()) { "Git line marker controller has been closed" }
        if (changes.isEmpty()) return false
        changes = emptyMap()
        invalidateOnEditor()
        return true
    }

    override fun getExtraStyles(line: Int, styles: MutableList<LineAnchorStyle>) {
        if (closed.get() || !isEnabled) return
        val change = changes[line] ?: return
        val color = when (change) {
            ZeroEditorGitLineChange.ADDED -> editor.gitColors.added
            ZeroEditorGitLineChange.MODIFIED -> editor.gitColors.modified
            ZeroEditorGitLineChange.DELETED -> editor.gitColors.deleted
            ZeroEditorGitLineChange.CONFLICTED -> editor.gitColors.conflicted
        }
        styles.add(LineGutterBackground(line) { color })
    }

    private fun invalidateOnEditor() {
        editor.post {
            if (!closed.get()) editor.invalidate()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        changes = emptyMap()
        editor.unregisterExtraStylesProvider(this)
        editor.post { editor.invalidate() }
    }
}

/** Semantic change categories supplied by the host's Git diff model. */
enum class ZeroEditorGitLineChange {
    ADDED,
    MODIFIED,
    DELETED,
    CONFLICTED,
}

/** Pure snapshot normalization, kept independent from Android View state for JVM tests. */
internal object ZeroEditorGitLineMarkerMapper {

    fun normalize(
        changes: Map<Int, ZeroEditorGitLineChange>,
        lineCount: Int,
    ): Map<Int, ZeroEditorGitLineChange> {
        require(lineCount >= 0) { "Line count must not be negative" }
        if (lineCount == 0 || changes.isEmpty()) return emptyMap()
        return changes.entries
            .asSequence()
            .filter { (line, _) -> line in 0 until lineCount }
            .sortedBy { (line, _) -> line }
            .associate { (line, change) -> line to change }
    }
}
