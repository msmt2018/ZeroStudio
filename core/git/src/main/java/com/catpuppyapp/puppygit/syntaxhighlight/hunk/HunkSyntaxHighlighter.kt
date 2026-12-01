package com.catpuppyapp.puppygit.syntaxhighlight.hunk

import androidx.annotation.WorkerThread
import androidx.compose.ui.text.SpanStyle
import com.catpuppyapp.puppygit.git.PuppyHunkAndLines
import com.catpuppyapp.puppygit.msg.OneTimeToast
import com.catpuppyapp.puppygit.syntaxhighlight.base.PLScope

/**
 * Diff hunk adapter. grammar-based grammar analysis is removed; normal diff line
 * styling (added, deleted and context) remains active.
 */
class HunkSyntaxHighlighter(val hunk: PuppyHunkAndLines) {
    @WorkerThread
    fun noMoreMemory(noMoreMemToaster: OneTimeToast): Boolean =
        hunk.diffItemSaver.syntaxDisabledOrNoMoreMem(noMoreMemToaster)
    fun analyze(scope: PLScope, noMoreMemToaster: OneTimeToast) = Unit
    fun release() = Unit
    fun cleanOldLanguage() = Unit
}

data class LineStylePart(val start: Int, val end: Int, val style: SpanStyle)
