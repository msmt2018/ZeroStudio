package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.styling.color.ConstColor
import io.github.rosemoe.sora.lang.styling.inlayHint.ColorInlayHint
import io.github.rosemoe.sora.lang.styling.inlayHint.InlayHintProvider
import io.github.rosemoe.sora.lang.styling.inlayHint.InlayHintsContainer
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.TextRange
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern

/**
 * Generates color swatch inlays for hexadecimal color literals.
 *
 * Document snapshots are bounded and taken on the UI thread; parsing immutable strings happens on
 * a worker dispatcher. Only the latest generation is published. The scan limits prevent this
 * optional decoration from turning a large document edit into an unbounded full-file scan.
 */
class ZeroEditorColorPreviewProvider(
    private val editor: CodeEditor,
    private val isEnabled: () -> Boolean = { true },
    private val hasNativeColorHints: () -> Boolean = { false },
    private val debounceMillis: Long = 180L,
    private val maxScanLines: Int = DEFAULT_MAX_SCAN_LINES,
    private val maxScanCharacters: Int = DEFAULT_MAX_SCAN_CHARACTERS,
    private val maxHints: Int = DEFAULT_MAX_HINTS,
) : InlayHintProvider {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicLong(0L)
    private val disposed = AtomicBoolean(false)
    private var updateJob: Job? = null

    @Volatile
    private var cachedHints: InlayHintsContainer? = null

    private val contentSubscription =
        editor.subscribeAlways(ContentChangeEvent::class.java) { requestUpdate() }

    init {
        require(debounceMillis >= 0L) { "debounceMillis must not be negative" }
        require(maxScanLines > 0) { "maxScanLines must be positive" }
        require(maxScanCharacters > 0) { "maxScanCharacters must be positive" }
        require(maxHints > 0) { "maxHints must be positive" }
        editor.registerInlayHintProvider(this)
        requestUpdate()
    }

    fun requestUpdate() {
        if (disposed.get()) return
        val requestGeneration = generation.incrementAndGet()
        updateJob?.cancel()
        updateJob = scope.launch {
            if (debounceMillis > 0L) delay(debounceMillis)

            val lines = withContext(Dispatchers.Main.immediate) {
                if (disposed.get() || !isEnabled() || hasNativeColorHints()) {
                    emptyList()
                } else {
                    snapshotBoundedLines()
                }
            }

            val nextHints = if (lines.isEmpty()) {
                null
            } else {
                withContext(Dispatchers.Default) { parseLines(lines) }
            }

            withContext(Dispatchers.Main.immediate) {
                if (!disposed.get() && generation.get() == requestGeneration) {
                    cachedHints = nextHints
                    editor.invalidateInlayHints()
                }
            }
        }
    }

    override fun provideInlayHints(container: InlayHintsContainer) {
        cachedHints?.let(container::addAll)
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        generation.incrementAndGet()
        contentSubscription.unsubscribe()
        updateJob?.cancel()
        scope.cancel()
        cachedHints = null
        editor.unregisterInlayHintProvider(this)
    }

    private fun snapshotBoundedLines(): List<String> {
        val content = editor.text
        val lineLimit = minOf(content.lineCount, maxScanLines)
        val result = ArrayList<String>(lineLimit.coerceAtMost(256))
        var remainingCharacters = maxScanCharacters

        for (lineIndex in 0 until lineLimit) {
            if (remainingCharacters <= 0) break
            val line = content.getLineString(lineIndex)
            val boundedLine =
                if (line.length <= remainingCharacters) line
                else line.substring(0, remainingCharacters)
            result += boundedLine
            remainingCharacters -= boundedLine.length
        }
        return result
    }

    private fun parseLines(lines: List<String>): InlayHintsContainer? {
        val result = InlayHintsContainer()
        var hintCount = 0

        for ((lineIndex, line) in lines.withIndex()) {
            val matcher = COLOR_PATTERN.matcher(line)
            while (matcher.find()) {
                val color = ZeroEditorHexColorParser.parse(matcher.group()) ?: continue
                result.add(
                    ColorInlayHint(
                        lineIndex,
                        matcher.start(),
                        ConstColor(color),
                        TextRange(
                            CharPosition(lineIndex, matcher.start()),
                            CharPosition(lineIndex, matcher.end()),
                        ),
                    ),
                )
                hintCount++
                if (hintCount >= maxHints) return result
            }
        }
        return result.takeUnless { it.isEmpty() }
    }

    private companion object {
        const val DEFAULT_MAX_SCAN_LINES = 4096
        const val DEFAULT_MAX_SCAN_CHARACTERS = 512 * 1024
        const val DEFAULT_MAX_HINTS = 2048

        val COLOR_PATTERN: Pattern =
            Pattern.compile(
                "(?<![A-Za-z0-9_])#([A-Fa-f0-9]{3}|[A-Fa-f0-9]{4}|[A-Fa-f0-9]{6}|[A-Fa-f0-9]{8})(?![A-Za-z0-9_])",
            )
    }
}

/**
 * Parses CSS-style hexadecimal colors into Android ARGB integers.
 *
 * Four- and eight-digit forms use CSS RGBA ordering, not Android's AARRGGBB ordering.
 */
internal object ZeroEditorHexColorParser {

    fun parse(value: String): Int? {
        if (value.length < 4 || value[0] != '#') return null
        val digits = value.substring(1)
        return when (digits.length) {
            3 -> {
                val red = expand(digits[0]) ?: return null
                val green = expand(digits[1]) ?: return null
                val blue = expand(digits[2]) ?: return null
                argb(0xFF, red, green, blue)
            }
            4 -> {
                val red = expand(digits[0]) ?: return null
                val green = expand(digits[1]) ?: return null
                val blue = expand(digits[2]) ?: return null
                val alpha = expand(digits[3]) ?: return null
                argb(alpha, red, green, blue)
            }
            6 -> {
                val red = parseByte(digits, 0) ?: return null
                val green = parseByte(digits, 2) ?: return null
                val blue = parseByte(digits, 4) ?: return null
                argb(0xFF, red, green, blue)
            }
            8 -> {
                val red = parseByte(digits, 0) ?: return null
                val green = parseByte(digits, 2) ?: return null
                val blue = parseByte(digits, 4) ?: return null
                val alpha = parseByte(digits, 6) ?: return null
                argb(alpha, red, green, blue)
            }
            else -> null
        }
    }

    private fun expand(character: Char): Int? {
        val value = character.digitToIntOrNull(16) ?: return null
        return value * 17
    }

    private fun parseByte(value: String, start: Int): Int? =
        value.substring(start, start + 2).toIntOrNull(16)

    private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}
