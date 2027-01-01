package com.zerostudio.idea.editor.api

import android.graphics.Color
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
 * The provider snapshots document lines on the UI thread, parses immutable strings on a worker
 * dispatcher, and publishes only the newest result back on the UI thread. A host can suppress
 * local previews when its connected language server already supplies semantic color hints.
 */
class ZeroEditorColorPreviewProvider(
    private val editor: CodeEditor,
    private val isEnabled: () -> Boolean = { true },
    private val hasNativeColorHints: () -> Boolean = { false },
    private val debounceMillis: Long = 180L,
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
                    val content = editor.text
                    List(content.lineCount) { line ->
                        content.getLineString(line)
                    }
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

    private fun parseLines(lines: List<String>): InlayHintsContainer? {
        val result = InlayHintsContainer()
        lines.forEachIndexed { lineIndex, line ->
            val matcher = COLOR_PATTERN.matcher(line)
            while (matcher.find()) {
                val color = parseHexColor(matcher.group()) ?: continue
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
            }
        }
        return result.takeUnless { it.isEmpty() }
    }

    private fun parseHexColor(value: String): Int? {
        val digits = value.drop(1)
        val normalized = when (digits.length) {
            3 -> buildString(6) {
                digits.forEach { append(it).append(it) }
            }
            6, 8 -> digits
            else -> return null
        }
        return runCatching { Color.parseColor("#$normalized") }.getOrNull()
    }

    private companion object {
        val COLOR_PATTERN: Pattern =
            Pattern.compile(
                "(?<![A-Za-z0-9_])#([A-Fa-f0-9]{3}|[A-Fa-f0-9]{6}|[A-Fa-f0-9]{8})(?![A-Za-z0-9_])",
            )
    }
}
