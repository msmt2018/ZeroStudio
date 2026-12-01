package com.catpuppyapp.puppygit.git

import com.catpuppyapp.puppygit.constants.Cons
import com.github.git24j.core.Diff
import java.util.EnumSet
import java.util.TreeMap

/**
 * UI-independent result of comparing one repository path.
 *
 * This model contains Git diff metadata and raw line content only. Rendering, syntax
 * highlighting, line pairing visuals, image previews, and editor state belong to the
 * host application's editor module.
 */
data class GitDiffItem(
    var relativePathUnderRepo: String = "",
    var fromTo: String = Cons.gitDiffFromIndexToWorktree,
    var oldFileOid: String = "",
    var newFileOid: String = "",
    var newFileSize: Long = 0L,
    var oldFileSize: Long = 0L,
    var isContentSizeOverLimit: Boolean = false,
    var flags: EnumSet<Diff.FlagT> = EnumSet.of(Diff.FlagT.NOT_BINARY),
    var hunks: MutableList<GitDiffHunkAndLines> = mutableListOf(),
    var isFileModified: Boolean = false,
    var addedLines: Int = 0,
    var deletedLines: Int = 0,
    var allLines: Int = 0,
    var maxLineNum: Int = 0,
    var hasEofLine: Boolean = false,
    var changeType: String = Cons.gitStatusUnmodified,
) {
    fun getEfficientFileSize(): Long = if (newFileSize > 0L) newFileSize else oldFileSize

    /** Assign a stable sequential index to grouped diff rows for editor consumption. */
    fun generateFakeIndexForGroupedLines() {
        hunks.forEach { hunk ->
            var index = -1
            hunk.groupedLines.values.forEach { lines ->
                listOf(
                    GitDiffLineOriginType.CONTEXT,
                    GitDiffLineOriginType.CONTEXT_EOFNL,
                    GitDiffLineOriginType.DELETION,
                    GitDiffLineOriginType.DEL_EOFNL,
                    GitDiffLineOriginType.ADDITION,
                    GitDiffLineOriginType.ADD_EOFNL,
                ).forEach { origin ->
                    lines[origin]?.fakeIndexOfGroupedLine = ++index
                }
            }
        }
    }
}

class GitDiffHunkAndLines(
    val diffItem: GitDiffItem,
) {
    var hunk: GitDiffHunk = GitDiffHunk()
    val lines: MutableList<GitDiffLine> = mutableListOf()
    var addedLinesCount: Int = 0
    var deletedLinesCount: Int = 0
    val groupedLines: TreeMap<Int, MutableMap<String, GitDiffLine>> = TreeMap()

    fun addLine(line: GitDiffLine) {
        lines.add(line)
        groupedLines.getOrPut(line.lineNum) { linkedMapOf() }[line.originType] = line
        when (line.originType) {
            GitDiffLineOriginType.ADDITION -> addedLinesCount++
            GitDiffLineOriginType.DELETION -> deletedLinesCount++
        }
    }
}

class GitDiffHunk {
    var header: String = ""
}

data class GitDiffLine(
    var originType: String = "",
    var oldLineNum: Int = -1,
    var newLineNum: Int = -1,
    var contentLen: Int = 0,
    var content: String = "",
    var lineNum: Int = 1,
    var howManyLines: Int = 0,
    var fakeIndexOfGroupedLine: Int = 0,
) {
    fun getAValidLineNum(): Int = if (newLineNum < 0) oldLineNum else newLineNum
    fun getContentNoLineBreak(): String =
        if (GitDiffLineOriginType.isEofLine(originType)) "" else content.removeSuffix("\n").removeSuffix("\r")
}

object GitDiffLineOriginType {
    val HUNK_HEADER = Diff.Line.OriginType.HUNK_HDR.toString()
    val ADDITION = Diff.Line.OriginType.ADDITION.toString()
    val DELETION = Diff.Line.OriginType.DELETION.toString()
    val CONTEXT = Diff.Line.OriginType.CONTEXT.toString()
    val CONTEXT_EOFNL = Diff.Line.OriginType.CONTEXT_EOFNL.toString()
    val ADD_EOFNL = Diff.Line.OriginType.ADD_EOFNL.toString()
    val DEL_EOFNL = Diff.Line.OriginType.DEL_EOFNL.toString()

    fun isEofLine(originType: String): Boolean =
        originType == CONTEXT_EOFNL || originType == ADD_EOFNL || originType == DEL_EOFNL
}
