package com.zerostudio.idea.editor.api

import android.os.Looper
import android.view.View
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.lang.styling.color.ConstColor
import io.github.rosemoe.sora.lang.styling.inlayHint.ColorInlayHint
import io.github.rosemoe.sora.lang.styling.inlayHint.InlayHintProvider
import io.github.rosemoe.sora.lang.styling.inlayHint.InlayHintsContainer
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.TextRange
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent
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
 * Generates color swatch inlays for hexadecimal color literals near the viewport.
 *
 * Sora Content and Layout are read only on the editor thread. The snapshot is restricted to the
 * visible line range plus a bounded prefetch window, then immutable strings are parsed on a worker.
 * Scroll and content events are debounced; a new request immediately invalidates old hints.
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

    private data class LineSnapshot(
        val documentLine: Int,
        val text: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicLong(0L)
    private val disposed = AtomicBoolean(false)

    @Volatile
    private var updateJob: Job? = null

    @Volatile
    private var cachedHints: InlayHintsContainer? = null

    private val contentSubscription =
        editor.subscribeEvent<ContentChangeEvent> { _, _ -> requestUpdate(clearExisting = true) }

    private val scrollSubscription =
        editor.subscribeEvent<ScrollEvent> { _, _ -> requestUpdate(clearExisting = false) }

    private val layoutChangeListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        requestUpdate(clearExisting = false)
    }

    init {
        require(debounceMillis >= 0L) { "debounceMillis must not be negative" }
        require(maxScanLines > 0) { "maxScanLines must be positive" }
        require(maxScanCharacters > 0) { "maxScanCharacters must be positive" }
        require(maxHints > 0) { "maxHints must be positive" }
        editor.registerInlayHintProvider(this)
        editor.addOnLayoutChangeListener(layoutChangeListener)
        requestUpdate()
    }

    fun requestUpdate(clearExisting: Boolean = true) {
        if (disposed.get()) return
        val requestGeneration = generation.incrementAndGet()
        updateJob?.cancel()
        if (clearExisting) cachedHints = null
        invalidateOnEditorThread()

        updateJob = scope.launch {
            if (debounceMillis > 0L) delay(debounceMillis)

            val lines = withContext(Dispatchers.Main.immediate) {
                if (disposed.get() || !isEnabled() || hasNativeColorHints()) {
                    emptyList()
                } else {
                    snapshotViewportLines()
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
        scrollSubscription.unsubscribe()
        editor.removeOnLayoutChangeListener(layoutChangeListener)
        updateJob?.cancel()
        scope.cancel()
        cachedHints = null
        editor.unregisterInlayHintProvider(this)
    }

    private fun snapshotViewportLines(): List<LineSnapshot> {
        val content = editor.text
        val lineCount = content.lineCount
        if (lineCount <= 0) return emptyList()

        val visibleStart = editor.firstVisibleLine.coerceIn(0, lineCount - 1)
        val visibleEnd = editor.lastVisibleLine.coerceIn(visibleStart, lineCount - 1)
        val lineBudget = minOf(maxScanLines, DEFAULT_MAX_SCAN_LINES)
        val prefetch = minOf(DEFAULT_PREFETCH_LINES, (lineBudget - 1).coerceAtLeast(0) / 2)
        val startLine = (visibleStart - prefetch).coerceAtLeast(0)
        val endLine = minOf(
            lineCount - 1,
            visibleEnd + prefetch,
            startLine + lineBudget - 1,
        )

        val result = ArrayList<LineSnapshot>((endLine - startLine + 1).coerceAtMost(256))
        var remainingCharacters = minOf(maxScanCharacters, DEFAULT_MAX_SCAN_CHARACTERS)
        for (lineIndex in startLine..endLine) {
            if (remainingCharacters <= 0) break
            val line = content.getLineString(lineIndex)
            val boundedLine = if (line.length <= remainingCharacters) {
                line
            } else {
                line.substring(0, remainingCharacters)
            }
            result += LineSnapshot(lineIndex, boundedLine)
            remainingCharacters -= boundedLine.length
        }
        return result
    }

    private fun parseLines(lines: List<LineSnapshot>): InlayHintsContainer? {
        val result = InlayHintsContainer()
        var hintCount = 0

        for (lineSnapshot in lines) {
            val matcher = COLOR_PATTERN.matcher(lineSnapshot.text)
            while (matcher.find()) {
                val color = ZeroEditorHexColorParser.parse(matcher.group()) ?: continue
                result.add(
                    ColorInlayHint(
                        lineSnapshot.documentLine,
                        matcher.start(),
                        ConstColor(color),
                        TextRange(
                            CharPosition(lineSnapshot.documentLine, matcher.start()),
                            CharPosition(lineSnapshot.documentLine, matcher.end()),
                        ),
                    ),
                )
                hintCount++
                if (hintCount >= maxHints.coerceAtMost(DEFAULT_MAX_HINTS)) return result
            }
        }
        return result.takeUnless { it.isEmpty() }
    }

    private fun invalidateOnEditorThread() {
        if (disposed.get()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!disposed.get()) editor.invalidateInlayHints()
        } else {
            editor.post {
                if (!disposed.get()) editor.invalidateInlayHints()
            }
        }
    }

    private companion object {
        const val DEFAULT_MAX_SCAN_LINES = 256
        const val DEFAULT_MAX_SCAN_CHARACTERS = 64 * 1024
        const val DEFAULT_MAX_HINTS = 512
        const val DEFAULT_PREFETCH_LINES = 64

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
