package com.zerostudio.idea.git.syntaxhighlight.codeeditor

import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.line.LineAnchorStyle
import io.github.rosemoe.sora.lang.styling.line.LineBackground
import io.github.rosemoe.sora.lang.styling.line.LineGutterBackground
import io.github.rosemoe.sora.lang.styling.line.LineSideIcon
import io.github.rosemoe.sora.lang.styling.line.LineStyles
import io.github.rosemoe.sora.util.MutableInt
import java.util.concurrent.ConcurrentHashMap

/**
 * Deep-copy the mutable parts of Sora styles that PuppyGit adjusts between
 * editor snapshots. Span objects and code-block coordinates must not be shared.
 */
fun Styles.copy(): Styles {
    val result = Styles()
    result.suppressSwitch = suppressSwitch
    result.indentCountMode = indentCountMode

    spans?.let { source ->
        val builder = MappedSpans.Builder(source.lineCount)
        val reader = source.read()
        for (line in 0 until source.lineCount) {
            reader.moveToLine(line)
            reader.getSpansOnLine(line).forEach { builder.add(line, it.copy()) }
        }
        builder.addNormalIfNull()
        builder.determine((source.lineCount - 1).coerceAtLeast(0))
        result.spans = builder.build()
    }

    fun copyBlock(block: CodeBlock) = CodeBlock().also {
        it.startLine = block.startLine
        it.startColumn = block.startColumn
        it.endLine = block.endLine
        it.endColumn = block.endColumn
        it.toBottomOfEndLine = block.toBottomOfEndLine
    }

    // The shared Sora Editor module does not expose the vendored fork's
    // internal blocksByStart cache. Styles.finishBuilding() rebuilds its
    // derived block ordering when the copied styles are consumed.
    blocks?.let { result.blocks = it.map(::copyBlock).toMutableList() }

    lineStyles?.let { source ->
        val copied = ArrayList<LineStyles>(source.size)
        val counts = ConcurrentHashMap<Class<*>, MutableInt>()
        source.forEach { lineStyle ->
            val newLineStyle = LineStyles(lineStyle.line)
            repeat(lineStyle.getElementCount()) { index ->
                val original = lineStyle.getElementAt(index)
                val clone: LineAnchorStyle = when (original) {
                    is LineBackground -> original.copy()
                    is LineGutterBackground -> LineGutterBackground(original.line, original.color)
                    is LineSideIcon -> original.copy()
                    else -> original
                }
                clone.customData = original.customData
                newLineStyle.addStyle(clone)
                counts.computeIfAbsent(clone.javaClass) { MutableInt(0) }.increase()
            }
            copied.add(newLineStyle)
        }
        result.lineStyles = copied
        if (styleTypeCount != null) result.styleTypeCount = counts
    }

    return result
}
