package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher

/**
 * Small product-facing facade over Sora's asynchronous search engine.
 *
 * Matching is performed by Sora on its worker thread. Search results are not immediately available;
 * callers should observe Sora's PublishSearchResultEvent before presenting a final match count.
 */
class ZeroEditorSearchController(
    private val editor: CodeEditor,
) {

    private val searcher: EditorSearcher
        get() = editor.searcher

    val isSearching: Boolean
        get() = searcher.hasQuery()

    val matchedPositionCount: Int
        get() = if (isSearching) searcher.matchedPositionCount else 0

    val isMatchedPositionSelected: Boolean
        get() = isSearching && searcher.isMatchedPositionSelected

    fun search(
        query: String,
        caseInsensitive: Boolean = false,
        wholeWord: Boolean = false,
        regularExpression: Boolean = false,
    ) {
        require(query.isNotEmpty()) { "Search query must not be empty" }
        require(!(wholeWord && regularExpression)) {
            "Whole-word and regular-expression modes cannot be enabled together"
        }

        val type =
            when {
                regularExpression -> EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION
                wholeWord -> EditorSearcher.SearchOptions.TYPE_WHOLE_WORD
                else -> EditorSearcher.SearchOptions.TYPE_NORMAL
            }
        searcher.search(
            query,
            EditorSearcher.SearchOptions(type, caseInsensitive),
        )
    }

    fun setCyclicNavigation(enabled: Boolean) {
        searcher.isCyclicJumping = enabled
    }

    fun next(): Boolean =
        if (isSearching) searcher.gotoNext() else false

    fun previous(): Boolean =
        if (isSearching) searcher.gotoPrevious() else false

    fun replaceCurrent(replacement: String): Boolean {
        if (!isSearching || !editor.isEditable) return false
        searcher.replaceCurrentMatch(replacement)
        return true
    }

    /**
     * Delegates replace-all to Sora. Sora performs replacement on a worker thread and presents its
     * own progress dialog; applications needing a custom UI should build a separate replacement
     * workflow over immutable document snapshots.
     */
    fun replaceAll(replacement: String, onSucceeded: (() -> Unit)? = null): Boolean {
        if (!isSearching || !editor.isEditable) return false
        searcher.replaceAll(replacement, onSucceeded?.let { callback -> Runnable(callback) })
        return true
    }

    fun stop() {
        if (searcher.hasQuery()) searcher.stopSearch()
    }
}
