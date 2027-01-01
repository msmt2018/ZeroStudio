package com.zerostudio.idea.editor.api

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.KeyEvent
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import io.github.rosemoe.sora.graphics.inlayHint.ColorInlayHintRenderer
import io.github.rosemoe.sora.graphics.inlayHint.TextInlayHintRenderer
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.editor.api.EditorChangeSubscriber
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.LineSeparator
import io.github.rosemoe.sora.text.TextRange
import io.github.rosemoe.sora.util.IntPair
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.subscribeEvent
import io.github.rosemoe.sora.widget.EditorRenderer
import io.github.rosemoe.sora.widget.layout.Layout
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import java.util.regex.Matcher

/**
 * ZeroStudio's concrete Sora editor widget.
 *
 * This class is the editor View itself, not a Compose wrapper or a delegate around another
 * CodeEditor instance. Sora remains responsible for text storage, layout, rendering, selection,
 * IME, keyboard input, undo/redo, search and completion. ZeroEditor adds product defaults and
 * integration points without reimplementing those engine facilities.
 */
@Suppress("NOTHING_TO_INLINE")
class ZeroEditor : CodeEditor {

    protected override fun createContent(source: CharSequence): Content =
        ZeroEditorContent(source)

    override fun onCreateRenderer(): EditorRenderer = ZeroEditorRenderer(this)

    override fun wrapLayout(baseLayout: Layout): Layout {
        val model = foldingModelValue ?: return baseLayout
        if (model.isEmpty) return baseLayout
        return ZeroEditorFoldingLayout(baseLayout, text, model, getRowHeight().coerceAtLeast(1))
    }

    override fun unwrapLayout(decoratedLayout: Layout): Layout =
        (decoratedLayout as? ZeroEditorFoldingLayout)?.delegateLayout() ?: decoratedLayout

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) :
        super(context, attrs, defStyleAttr)

    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val secondaryCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val secondarySelectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val released = AtomicBoolean(false)
    private var foldingModelValue: ZeroEditorFoldingModel? = null
    private var disposeFoldingSubscription: (() -> Unit)? = null
    private var zeroTextActionWindow: ZeroEditorTextActionWindow? = null
    private var pointerInputListener: ZeroEditorPointerInputListener? = null
    private var hostKeyEventHandler: ((KeyEvent) -> Boolean)? = null
    private var colorPreviewProvider: ZeroEditorColorPreviewProvider? = null
    private var appliedSettings: ZeroEditorSettings? = null
    private var editorConfig: ZeroEditorConfig = ZeroEditorConfig()

    /** Editor-scoped commands; application-wide command ownership stays in the IDE host. */
    val commandRegistry: ZeroEditorCommandRegistry = ZeroEditorCommandRegistry()

    val editingActions: ZeroEditorEditingActions by lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorEditingActions(this)
    }

    private val searchControllerDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorSearchController(this)
    }

    /** Tracks secondary Sora Cursor instances and their Content position mappings. */
    private val multiCursorControllerDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorMultiCursorController(
            contentProvider = { text },
            settingsProvider = { multiCursorSettings },
            onCursorsChanged = { postInvalidateOnAnimation() },
        )
    }

    val multiCursorController: ZeroEditorMultiCursorController
        get() = multiCursorControllerDelegate.value

    val searchController: ZeroEditorSearchController
        get() = searchControllerDelegate.value

    /** Editor-local bookmarks rendered through Sora's line-side-icon extension point. */
    private val bookmarksDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorBookmarkController(this)
    }

    val bookmarks: ZeroEditorBookmarkController
        get() = bookmarksDelegate.value

    private val gitLineMarkersDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorGitLineMarkerController(this)
    }

    /** Host-fed Git diff markers rendered in Sora's gutter. */
    val gitLineMarkers: ZeroEditorGitLineMarkerController
        get() = gitLineMarkersDelegate.value

    private val diagnosticsDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorDiagnosticsController(this)
    }

    /** Editor-local diagnostics adapter backed by Sora's native diagnostic rendering. */
    val diagnosticController: ZeroEditorDiagnosticsController
        get() = diagnosticsDelegate.value

    private val markdownEditingDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorMarkdownEditing(this)
    }

    val markdownEditing: ZeroEditorMarkdownEditing
        get() = markdownEditingDelegate.value

    private val intelligentFeaturesDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorIntelligentFeatureRegistry().apply {
            register(markdownEditingDelegate.value)
            register(ZeroEditorHtmlTagAutoCloser(this@ZeroEditor))
        }
    }

    val intelligentFeatures: ZeroEditorIntelligentFeatureRegistry
        get() = intelligentFeaturesDelegate.value

    val htmlTagAutoCloser: ZeroEditorHtmlTagAutoCloser?
        get() = intelligentFeatures.snapshot().filterIsInstance<ZeroEditorHtmlTagAutoCloser>().firstOrNull()

    private val snippetsDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorSnippetController(this)
    }

    val snippets: ZeroEditorSnippetController
        get() = snippetsDelegate.value

    val lineActions: ZeroEditorLineActions by lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorLineActions(this)
    }

    var lineEnding: ZeroEditorLineEnding = ZeroEditorLineEnding.LF
        private set

    var insertFinalNewline: Boolean = false
        private set

    var trimTrailingWhitespace: Boolean = false
        private set

    var gitColors: ZeroEditorGitColors = ZeroEditorGitColors()
        private set

    /** Per-editor folding state; visual rows are supplied by the Sora Layout decorator. */
    val foldingModel: ZeroEditorFoldingModel
        get() = checkNotNull(foldingModelValue) { "ZeroEditor folding model is not initialized" }

    private val foldingGutterDelegate = lazy(LazyThreadSafetyMode.NONE) {
        ZeroEditorFoldingGutterController(this, foldingModel)
    }

    /** Native Sora gutter projection for collapsed fold headers. */
    val foldingGutter: ZeroEditorFoldingGutterController
        get() = foldingGutterDelegate.value

    init {
        foldingModelValue = ZeroEditorFoldingModel()
        foldingGutter
        val foldingSubscription = subscribeEvent<io.github.rosemoe.sora.event.ContentChangeEvent> { event, _ ->
            val model = foldingModelValue ?: return@subscribeEvent
            val start = event.changeStart
            val changedLines = countLineSeparators(event.changedText)
            val changed = when (event.action) {
                io.github.rosemoe.sora.event.ContentChangeEvent.ACTION_SET_NEW_TEXT -> model.clear()
                io.github.rosemoe.sora.event.ContentChangeEvent.ACTION_INSERT -> model.onLinesChanged(
                    startLine = start.line,
                    endLine = start.line,
                    startColumn = start.column,
                    insertedLineCount = changedLines,
                    deletedLineCount = 0,
                )
                io.github.rosemoe.sora.event.ContentChangeEvent.ACTION_DELETE -> model.onLinesChanged(
                    startLine = start.line,
                    endLine = event.changeEnd.line,
                    startColumn = start.column,
                    insertedLineCount = 0,
                    deletedLineCount = changedLines,
                )
                else -> false
            }
            if (changed || !model.isEmpty) {
                val refresh = { if (!released.get()) refreshFoldingLayout() }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    refresh()
                } else {
                    Handler(Looper.getMainLooper()).post { refresh() }
                }
            }
        }
        disposeFoldingSubscription = { foldingSubscription.unsubscribe() }
        setEditorLanguage(createConfiguredLanguage(editorLanguage))
        getComponent(EditorAutoCompletion::class.java).setEnabledAnimation(true)
        ZeroEditorTextActionWindow(this).also { window ->
            replaceComponent(EditorTextActionWindow::class.java, window)
            zeroTextActionWindow = window
        }
        registerInlayHintRenderers(
            TextInlayHintRenderer.DefaultInstance,
            ColorInlayHintRenderer.DefaultInstance,
        )
        setColorScheme(ZeroEditorColorScheme(isDark = false))
        applySettings(ZeroEditorSettings())
        intelligentFeatures
        createLayout(true)
    }

    /**
     * Maps Material 3 theme roles to this editor's private Sora color scheme.
     * A new scheme is allocated per editor; the global Sora default is never mutated.
     */
    fun setThemeColors(
        isDarkMode: Boolean,
        selectionColors: TextSelectionColors,
        colorScheme: ColorScheme,
        gitColorScheme: ZeroEditorGitColors = gitColors,
    ) {
        val surface = if (isDarkMode) colorScheme.surfaceDim else colorScheme.surface
        val gutter = colorScheme.surfaceColorAtElevation(1.dp)

        setThemeColors(
            ZeroEditorThemeColors(
                isDarkMode = isDarkMode,
                editorSurface = surface.toArgb(),
                surfaceContainer = colorScheme.surfaceContainer.toArgb(),
                highSurfaceContainer = colorScheme.surfaceContainerHigh.toArgb(),
                highestSurfaceContainer = colorScheme.surfaceContainerHighest.toArgb(),
                onSurface = colorScheme.onSurface.toArgb(),
                primary = colorScheme.primary.toArgb(),
                selectionBackground = selectionColors.backgroundColor.toArgb(),
                selectionHandle = selectionColors.handleColor.toArgb(),
                gutter = gutter.toArgb(),
                currentLine = gutter.copy(alpha = 0.8f).toArgb(),
                divider = colorScheme.outlineVariant.toArgb(),
                error = colorScheme.error.toArgb(),
                warning = colorScheme.tertiary.toArgb(),
                git = gitColorScheme,
            ),
        )
    }

    /**
     * Applies an explicit theme snapshot. This overload is suitable for non-Compose hosts and tests.
     */
    fun setThemeColors(theme: ZeroEditorThemeColors) {
        check(!released.get()) { "ZeroEditor has already been released" }

        val scheme = ZeroEditorColorScheme(theme.isDarkMode).apply {
            setColor(EditorColorScheme.WHOLE_BACKGROUND, theme.editorSurface)
            setColor(EditorColorScheme.TEXT_NORMAL, theme.onSurface)
            setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, theme.gutter)
            setColor(EditorColorScheme.LINE_NUMBER, theme.onSurface)
            setColor(EditorColorScheme.LINE_NUMBER_CURRENT, theme.primary)
            setColor(EditorColorScheme.CURRENT_LINE, theme.currentLine)
            setColor(EditorColorScheme.LINE_DIVIDER, theme.divider)
            setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND, theme.selectionBackground)
            setColor(EditorColorScheme.SELECTION_HANDLE, theme.selectionHandle)
            setColor(EditorColorScheme.COMPLETION_WND_BACKGROUND, theme.surfaceContainer)
            setColor(EditorColorScheme.COMPLETION_WND_CORNER, theme.highestSurfaceContainer)
            setColor(EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY, theme.onSurface)
            setColor(EditorColorScheme.COMPLETION_WND_ITEM_CURRENT, theme.highSurfaceContainer)
            setColor(EditorColorScheme.TEXT_ACTION_WINDOW_BACKGROUND, theme.surfaceContainer)
            setColor(EditorColorScheme.TEXT_ACTION_WINDOW_ICON_COLOR, theme.onSurface)
            setColor(EditorColorScheme.PROBLEM_ERROR, theme.error)
            setColor(EditorColorScheme.PROBLEM_WARNING, theme.warning)
            setColor(EditorColorScheme.MINIMAP_BACKGROUND, theme.editorSurface)
        }

        gitColors = theme.git
        setColorScheme(scheme)
        invalidate()
    }


    /** Collapses the requested inclusive line range and rebuilds Sora's decorated layout. */
    fun foldLines(startLine: Int, endLine: Int): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        require(endLine < text.lineCount) { "Fold end line is outside the document" }
        val changed = foldingModel.fold(ZeroEditorFoldingRange(startLine, endLine))
        if (changed) refreshFoldingLayout()
        return changed
    }

    /** Expands the fold whose visible header is [startLine]. */
    fun unfoldLine(startLine: Int): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        val changed = foldingModel.unfold(startLine)
        if (changed) refreshFoldingLayout()
        return changed
    }

    /** Expands all folds. */
    fun clearFolds(): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        val changed = foldingModel.clear()
        if (changed) refreshFoldingLayout()
        return changed
    }

    private fun countLineSeparators(value: CharSequence): Int {
        var count = 0
        var index = 0
        while (index < value.length) {
            when (value[index]) {
                '\r' -> {
                    count++
                    if (index + 1 < value.length && value[index + 1] == '\n') index++
                }
                '\n', '\u2028', '\u2029' -> count++
            }
            index++
        }
        return count
    }

    private fun refreshFoldingLayout() {
        if (released.get()) return
        if (foldingGutterDelegate.isInitialized()) foldingGutterDelegate.value.refresh()
        createLayout(true)
        invalidate()
        requestLayout()
    }

    /** Current persisted multi-cursor preference snapshot. */
    val multiCursorSettings: ZeroEditorMultiCursorSettings
        get() = appliedSettings?.multiCursor ?: ZeroEditorMultiCursorSettings()

    /**
     * Whether the complete multi-cursor engine is currently available. The setting contract is
     * intentionally retained while this remains false; a preference must never imply that the
     * editor can already render, edit or expose secondary cursors.
     */
    val isMultiCursorAvailable: Boolean
        get() = !released.get()

    private fun activeMultiCursorEditRanges(): List<ZeroEditorSelectionRange>? {
        if (released.get() || !multiCursorSettings.enabled) return null
        val ranges = multiCursorController.editRanges(text) ?: return null
        return ranges.takeIf { it.size > 1 }
    }

    /**
     * Applies an IME commit to every active cursor/selection in one Sora Content batch.
     * Descending offsets keep the not-yet-processed ranges stable while Content's native
     * cursor/listener pipeline remaps the other positions.
     */
    override fun commitText(
        text: CharSequence,
        applyAutoIndent: Boolean,
        applySymbolCompletion: Boolean,
    ) {
        val ranges = activeMultiCursorEditRanges()
        if (ranges == null || text.isEmpty()) {
            super.commitText(text, applyAutoIndent, applySymbolCompletion)
            return
        }
        val content = this.text
        content.beginBatchEdit()
        try {
            ranges.asReversed().forEach { range ->
                val position = content.indexer.getCharPosition(range.startIndex)
                if (range.endIndex > range.startIndex) {
                    content.delete(range.startIndex, range.endIndex)
                }
                content.insert(position.line, position.column, text)
            }
        } finally {
            content.endBatchEdit()
        }
        invalidate()
    }

    /**
     * Applies backspace to every active cursor/selection. Grapheme-safe boundaries are delegated
     * to Android's text-layout helper for the current line; a cursor at column zero removes the
     * preceding line separator as one logical unit.
     */
    override fun deleteText() {
        val ranges = activeMultiCursorEditRanges()
        if (ranges == null) {
            super.deleteText()
            return
        }
        val content = text
        val deletions = ranges.mapNotNull { range ->
            if (range.startIndex != range.endIndex) {
                range.startIndex to range.endIndex
            } else if (range.startIndex > 0) {
                val position = content.indexer.getCharPosition(range.startIndex)
                val start = if (position.column == 0) {
                    range.startIndex - 1
                } else {
                    val line = content.getLine(position.line)
                    val previousColumn = TextUtils.getOffsetForBackspaceKey(line, position.column)
                    content.getCharIndex(position.line, previousColumn.coerceIn(0, position.column))
                }
                if (start < range.startIndex) start to range.startIndex else null
            } else {
                null
            }
        }
        if (deletions.isEmpty()) return
        content.beginBatchEdit()
        try {
            deletions.sortedByDescending { it.first }.forEach { (start, end) ->
                content.delete(start, end)
            }
        } finally {
            content.endBatchEdit()
        }
        invalidate()
    }

    /** Logical ID of the cursor currently represented by Sora's primary cursor. */
    val activeCursorId: Long?
        get() = multiCursorController.activeCursorId

    /** Promotes a secondary cursor to Sora's primary cursor without losing the previous primary. */
    fun activateSecondaryCursor(id: Long): Boolean =
        multiCursorController.activateCursor(id)

    /** Secondary cursor positions tracked by this editor. */
    val secondaryCursors: List<ZeroEditorCursorSnapshot>
        get() = multiCursorController.snapshot()

    /**
     * Resolves a screen-space point through Sora's active Layout and requests a secondary cursor
     * at that document position. Sora owns soft-wrap, bidi, sticky-line and scroll coordinate
     * conversion; this method deliberately does not reproduce any of those calculations.
     *
     * The point must be inside the editor's text region. Gutter and viewport chrome taps are
     * rejected so host gesture handlers can continue to use those areas independently.
     */
    /**
     * Resolves a viewport point to a document position using Sora's active Layout.
     *
     * Unlike text-editing hit tests, this method intentionally accepts gutter coordinates so the
     * Host can map its own gutter gestures (for example, fold-marker taps) without duplicating
     * scroll, sticky-line, soft-wrap or bidi calculations. It does not consume pointer events or
     * prescribe any gesture policy.
     */
    fun resolveDocumentPositionAtScreenPoint(x: Float, y: Float): CharPosition? {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0f || y < 0f || x >= width.toFloat() || y >= height.toFloat()) return null

        val packedPosition = getPointPositionOnScreen(x, y)
        val line = IntPair.getFirst(packedPosition)
        val column = IntPair.getSecond(packedPosition)
        if (line !in 0 until text.lineCount) return null
        if (column !in 0..text.getColumnCount(line)) return null
        return CharPosition(line, column)
    }

    fun resolveSecondaryCursorPositionAtScreenPoint(x: Float, y: Float): CharPosition? {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!multiCursorSettings.enabled) return null
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0f || y < 0f || x >= width.toFloat() || y >= height.toFloat()) return null
        if (!isScreenPointOnText(x, y)) return null

        val packedPosition = getPointPositionOnScreen(x, y)
        val line = IntPair.getFirst(packedPosition)
        val column = IntPair.getSecond(packedPosition)
        if (line !in 0 until text.lineCount) return null
        if (column !in 0..text.getColumnCount(line)) return null

        return text.indexer.getCharPosition(line, column).fromThis()
    }

    /**
     * Resolves two screen points to a normalized UTF-16 selection range using Sora's active
     * layout. This is deliberately a resolver only: it does not mutate a secondary cursor or
     * install a touch listener. The host can combine the returned range with its own gesture
     * lifecycle and a cursor ID when the complete multi-cursor runtime is enabled.
     */
    fun resolveSecondarySelectionRangeAtScreenPoints(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
    ): ZeroEditorResolvedSelectionRange? {
        val start = resolveSecondaryCursorPositionAtScreenPoint(startX, startY) ?: return null
        val end = resolveSecondaryCursorPositionAtScreenPoint(endX, endY) ?: return null
        val startIndex = text.getCharIndex(start.line, start.column)
        val endIndex = text.getCharIndex(end.line, end.column)
        if (startIndex == endIndex) return null
        return ZeroEditorResolvedSelectionRange(
            startIndex = minOf(startIndex, endIndex),
            endIndexExclusive = maxOf(startIndex, endIndex),
        )
    }

    /** Adds a secondary cursor at the same column on the preceding line. */
    fun addSecondaryCursorAbove(): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!multiCursorSettings.enabled || cursor.leftLine <= 0) return false
        val line = cursor.leftLine - 1
        val column = cursor.leftColumn.coerceAtMost(text.getColumnCount(line))
        val index = text.getCharIndex(line, column)
        return multiCursorController.addCursorAt(index) != null
    }

    /** Adds a secondary cursor at the same column on the following line. */
    fun addSecondaryCursorBelow(): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!multiCursorSettings.enabled || cursor.leftLine >= text.lineCount - 1) return false
        val line = cursor.leftLine + 1
        val column = cursor.leftColumn.coerceAtMost(text.getColumnCount(line))
        val index = text.getCharIndex(line, column)
        return multiCursorController.addCursorAt(index) != null
    }

    /**
     * Adds a selection for the next exact occurrence of the primary selection.
     * Search is bounded to the current document and wraps once from the beginning.
     */
    fun addNextOccurrenceCursor(): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!multiCursorSettings.enabled || !cursor.isSelected) return false
        val selected = getSelectedText()?.takeIf(String::isNotEmpty) ?: return false
        val content = text.toString()
        val lastSecondarySelectionEnd = multiCursorController.selectionRanges(text)
            ?.asSequence()
            ?.filter { it.cursorId != null }
            ?.maxOfOrNull { it.endIndex }
        val from = maxOf(cursorRange.endIndex, lastSecondarySelectionEnd ?: cursorRange.endIndex)
            .coerceIn(0, content.length)
        val primaryStart = cursorRange.startIndex
        fun addFirstAvailable(start: Int, limit: Int): Boolean {
            var candidate = content.indexOf(selected, start)
            while (candidate >= 0 && candidate < limit) {
                if (candidate != primaryStart &&
                    multiCursorController.addSelectionAt(candidate, candidate + selected.length) != null
                ) return true
                candidate = content.indexOf(selected, candidate + selected.length.coerceAtLeast(1))
            }
            return false
        }
        return addFirstAvailable(from, content.length) || addFirstAvailable(0, from)
    }

    /** Removes all secondary cursors and keeps the primary Sora cursor untouched. */
    fun clearSecondaryCursors() {
        if (released.get()) return
        multiCursorController.clearSecondaryCursors()
        invalidate()
    }

    /**
     * Creates a secondary cursor from a host-recognized pointer/tap gesture.
     *
     * The host retains ownership of gesture recognition; this method only resolves the event
     * through Sora's current layout and applies the resulting document offset through the
     * multi-cursor controller.
     */
    fun addSecondaryCursorAtScreenPoint(x: Float, y: Float): ZeroEditorCursorSnapshot? {
        val position = resolveSecondaryCursorPositionAtScreenPoint(x, y) ?: return null
        return multiCursorController.addCursorAt(text.getCharIndex(position.line, position.column))
    }

    /**
     * Creates a secondary selection from a host-recognized drag gesture.
     *
     * Coordinates are resolved by Sora, normalized to a half-open UTF-16 range, then validated
     * against every existing cursor and selection by the controller.
     */
    fun addSecondarySelectionAtScreenPoints(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
    ): ZeroEditorCursorSnapshot? {
        val range = resolveSecondarySelectionRangeAtScreenPoints(startX, startY, endX, endY)
            ?: return null
        return multiCursorController.addSelectionAt(range.startIndex, range.endIndexExclusive)
    }

    /** Moves an existing secondary cursor to a pointer-resolved document position. */
    fun moveSecondaryCursorToScreenPoint(id: Long, x: Float, y: Float): Boolean {
        val position = resolveSecondaryCursorPositionAtScreenPoint(x, y) ?: return false
        val index = text.getCharIndex(position.line, position.column)
        return multiCursorController.setCursorPosition(id, index)
    }

    /** Replaces an existing secondary cursor's selection using a pointer-resolved drag range. */
    fun setSecondarySelectionAtScreenPoints(
        id: Long,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
    ): Boolean {
        val range = resolveSecondarySelectionRangeAtScreenPoints(startX, startY, endX, endY)
            ?: return false
        return multiCursorController.setSelection(id, range.startIndex, range.endIndexExclusive)
    }

    /** Updates the host-persisted multi-cursor preference without claiming runtime support. */
    fun setMultiCursorSettings(settings: ZeroEditorMultiCursorSettings) {
        val current = appliedSettings ?: ZeroEditorSettings()
        applySettings(current.copy(multiCursor = settings))
    }

    /**
     * Applies app-level preferences. Values are validated before they reach Sora so invalid
     * settings cannot poison layout calculations or input behavior.
     */
    fun applySettings(settings: ZeroEditorSettings) {
        check(!released.get()) { "ZeroEditor has already been released" }
        require(settings.tabSize in 1..32) { "tabSize must be between 1 and 32" }
        require(settings.textSizeSp.isFinite() && settings.textSizeSp in 6f..100f) {
            "textSizeSp must be finite and between 6sp and 100sp"
        }
        require(settings.lineSpacingMultiplier.isFinite() && settings.lineSpacingMultiplier > 0f) {
            "lineSpacingMultiplier must be finite and greater than zero"
        }
        require(settings.minimumScalableTextSizeSp.isFinite() && settings.minimumScalableTextSizeSp > 0f)
        require(settings.maximumScalableTextSizeSp.isFinite() &&
            settings.maximumScalableTextSizeSp >= settings.minimumScalableTextSizeSp)
        settings.cursorBlinkPeriodMillis?.let {
            require(it in 0..10_000) { "cursorBlinkPeriodMillis must be between 0 and 10000" }
        }
        settings.verticalExtraSpaceFactor?.let {
            require(it.isFinite() && it in 0f..1f) { "verticalExtraSpaceFactor must be between 0 and 1" }
        }
        settings.dividerMarginLeftPx?.let {
            require(it.isFinite() && it >= 0f) { "dividerMarginLeftPx must be finite and non-negative" }
        }
        settings.dividerMarginRightPx?.let {
            require(it.isFinite() && it >= 0f) { "dividerMarginRightPx must be finite and non-negative" }
        }

        if (appliedSettings == settings) return

        props.deleteMultiSpaces = settings.tabSize
        props.deleteEmptyLineFast = settings.fastDeletion
        props.stickyScroll = settings.stickyScroll
        props.useICULibToSelectWords = settings.useIcuWordSelection
        props.selectCompletionItemOnEnterForSoftKbd = settings.selectCompletionOnEnter
        props.symbolPairAutoCompletion = settings.autoClosingBrackets
        props.autoIndent = settings.autoIndent
        props.showMinimap = settings.showMinimap

        tabWidth = settings.tabSize
        setPinLineNumber(settings.pinLineNumbers)
        isLineNumberEnabled = settings.showLineNumbers
        isCursorAnimationEnabled = settings.cursorAnimation
        setTextSize(settings.textSizeSp)
        setWordwrap(settings.wordWrap, true, true)
        lineSpacingMultiplier = settings.lineSpacingMultiplier
        isDisableSoftKbdIfHardKbdAvailable = settings.disableSoftKeyboardWithHardwareKeyboard
        setInputBehavior(settings.inputBehavior)

        lineEnding = settings.lineEnding
        lineSeparator = settings.lineEnding.separator
        insertFinalNewline = settings.insertFinalNewline
        trimTrailingWhitespace = settings.trimTrailingWhitespace

        props.indicatorWaveLength = settings.diagnosticWaveLength
        props.indicatorWaveWidth = settings.diagnosticWaveWidth
        props.indicatorWaveAmplitude = settings.diagnosticWaveAmplitude

        val density = resources.displayMetrics.scaledDensity
        setScaleTextSizes(
            settings.minimumScalableTextSizeSp * density,
            settings.maximumScalableTextSizeSp * density,
        )

        nonPrintablePaintingFlags =
            if (settings.renderWhitespace) {
                FLAG_DRAW_LINE_SEPARATOR or
                    FLAG_DRAW_WHITESPACE_LEADING or
                    FLAG_DRAW_WHITESPACE_INNER or
                    FLAG_DRAW_WHITESPACE_TRAILING or
                    FLAG_DRAW_WHITESPACE_FOR_EMPTY_LINE or
                    FLAG_DRAW_WHITESPACE_IN_SELECTION
            } else {
                0
            }

        lineNumberMarginLeft = settings.lineNumberMarginLeftPx
        searcher.isEnsureOccurrenceVisible = settings.ensureSearchOccurrenceVisible

        settings.ligaturesEnabled?.let(::setLigatureEnabled)
        settings.fontFeatureSettings?.let(::setFontFeatureSettings)
        settings.highlightCurrentLine?.let(::setHighlightCurrentLine)
        settings.highlightCurrentBlock?.let(::setHighlightCurrentBlock)
        settings.stickyTextSelection?.let(::setStickyTextSelection)
        settings.highlightBracketPairs?.let(::setHighlightBracketPair)
        settings.lineNumberPanelEnabled?.let(::setDisplayLnPanel)
        settings.horizontalScrollbarEnabled?.let(::setHorizontalScrollBarEnabled)
        settings.verticalScrollbarEnabled?.let(::setVerticalScrollBarEnabled)
        settings.cursorBlinkPeriodMillis?.let(::setCursorBlinkPeriod)
        settings.verticalExtraSpaceFactor?.let(::setVerticalExtraSpaceFactor)
        if (settings.dividerMarginLeftPx != null || settings.dividerMarginRightPx != null) {
            setDividerMargin(
                settings.dividerMarginLeftPx ?: dividerMarginLeft,
                settings.dividerMarginRightPx ?: dividerMarginRight,
            )
        }
        appliedSettings = settings
        invalidate()
    }

    /**
     * Applies resolved .editorconfig properties. File discovery and parsing remain in the document
     * configuration layer; this method performs no I/O.
     */
    fun applyEditorConfig(config: ZeroEditorConfig) {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (editorConfig == config) return

        val actualTabSize = config.indentSize ?: config.tabWidth
        if (actualTabSize != null) {
            require(actualTabSize in 1..32) { "EditorConfig tab size must be between 1 and 32" }
        }

        editorConfig = config
        if (config != ZeroEditorConfig()) appliedSettings = null
        if (actualTabSize != null) {
            props.deleteMultiSpaces = actualTabSize
            tabWidth = actualTabSize
        }

        val useTabs = when (config.indentStyle) {
            ZeroEditorIndentStyle.TABS -> true
            ZeroEditorIndentStyle.SPACES -> false
            null -> null
        }
        val language = editorLanguage
        if (language is ZeroEditorLanguageAdapter) {
            language.configureIndentation(useTabs, actualTabSize ?: tabWidth)
        } else {
            setEditorLanguage(createConfiguredLanguage(language))
        }

        config.endOfLine?.let {
            lineEnding = it
            lineSeparator = it.separator
        }
        config.insertFinalNewline?.let { insertFinalNewline = it }
        config.trimTrailingWhitespace?.let { trimTrailingWhitespace = it }
        invalidate()
    }

    /**
     * Builds the language away from the UI thread, then installs it on the main thread.
     * Sora language instances are owned by one editor and must not be shared between instances.
     * CPU-bound parsing/building belongs on Default; factories doing blocking I/O should switch
     * to Dispatchers.IO internally.
     */
    suspend fun configureLanguage(languageFactory: suspend () -> Language) {
        check(!released.get()) { "ZeroEditor has already been released" }
        val language = withContext(Dispatchers.Default) {
            languageFactory()
        }
        withContext(Dispatchers.Main.immediate) {
            check(!released.get()) { "ZeroEditor has already been released" }
            setEditorLanguage(createConfiguredLanguage(language))
        }
    }

    private fun createConfiguredLanguage(language: Language): Language {
        val useTabs = when (editorConfig.indentStyle) {
            ZeroEditorIndentStyle.TABS -> true
            ZeroEditorIndentStyle.SPACES -> false
            null -> null
        }
        return ZeroEditorLanguageAdapter(language).apply {
            configureIndentation(useTabs, editorConfig.indentSize ?: editorConfig.tabWidth ?: tabWidth)
        }
    }

    /**
     * Fire-and-forget language initialization. The returned Job is cancelled automatically by
     * [release].
     */
    fun configureLanguageAsync(languageFactory: suspend () -> Language): Job {
        check(!released.get()) { "ZeroEditor has already been released" }
        return lifecycleScope.launch { configureLanguage(languageFactory) }
    }

    fun setInputBehavior(inputBehavior: ZeroEditorInputBehavior) {
        inputType =
            when (inputBehavior) {
                ZeroEditorInputBehavior.NO_SUGGESTIONS ->
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                ZeroEditorInputBehavior.SUGGESTIONS ->
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                ZeroEditorInputBehavior.SUGGESTIONS_AUTOCORRECT ->
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            }
    }

    /**
     * Enables or disables local hexadecimal color previews.
     *
     * [hasNativeColorHints] should return true when the active language integration supplies
     * semantic color inlays, preventing duplicate previews. The callback must be non-blocking.
     */
    fun setColorPreviewsEnabled(
        enabled: Boolean,
        hasNativeColorHints: () -> Boolean = { false },
    ) {
        check(!released.get()) { "ZeroEditor has already been released" }
        if (!enabled) {
            colorPreviewProvider?.dispose()
            colorPreviewProvider = null
            return
        }
        if (colorPreviewProvider == null) {
            colorPreviewProvider = ZeroEditorColorPreviewProvider(
                editor = this,
                isEnabled = { !released.get() },
                hasNativeColorHints = hasNativeColorHints,
            )
        } else {
            colorPreviewProvider?.requestUpdate()
        }
    }

    /**
     * Adds a product action to Sora's native text-selection popup.
     * The popup and action buttons are owned by this editor instance.
     */
    fun registerTextAction(item: ZeroEditorTextActionItem) {
        check(!released.get()) { "ZeroEditor has already been released" }
        val window = checkNotNull(zeroTextActionWindow) {
            "ZeroEditor text-action window is not initialized"
        }
        window.registerAction(item)
    }

    fun unregisterTextAction(item: ZeroEditorTextActionItem) {
        zeroTextActionWindow?.unregisterAction(item)
    }

    fun clearTextActions() {
        zeroTextActionWindow?.clearActions()
    }

    fun applyFont(typeface: Typeface?) {
        check(!released.get()) { "ZeroEditor has already been released" }
        val resolved = typeface ?: Typeface.DEFAULT
        typefaceText = resolved
        typefaceLineNumber = resolved
    }

    /**
     * Loads a typeface from this application's assets without blocking the UI thread.
     * Returns false when the asset cannot be loaded; the current font remains unchanged.
     */
    suspend fun loadFontFromAsset(assetPath: String): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        val typeface = ZeroEditorFontLoader.loadFromAsset(context, assetPath) ?: return false
        withContext(Dispatchers.Main.immediate) {
            check(!released.get()) { "ZeroEditor has already been released" }
            applyFont(typeface)
        }
        return true
    }

    /**
     * Loads a typeface from a readable local file without blocking the UI thread.
     * Cache identity includes canonical path, modification time, and file length.
     */
    suspend fun loadFontFromFile(file: File): Boolean {
        check(!released.get()) { "ZeroEditor has already been released" }
        val typeface = ZeroEditorFontLoader.loadFromFile(file) ?: return false
        withContext(Dispatchers.Main.immediate) {
            check(!released.get()) { "ZeroEditor has already been released" }
            applyFont(typeface)
        }
        return true
    }

    fun loadFontFromAssetAsync(assetPath: String): Job =
        launchInLifecycle { loadFontFromAsset(assetPath) }

    fun loadFontFromFileAsync(file: File): Job =
        launchInLifecycle { loadFontFromFile(file) }

    /**
     * Registers work owned by this view. All launched work is cancelled when release() is called.
     */
    fun launchInLifecycle(block: suspend CoroutineScope.() -> Unit): Job {
        check(!released.get()) { "ZeroEditor has already been released" }
        return lifecycleScope.launch(block = block)
    }

    /**
     * Subscribes to the canonical document-change stream owned by the IDE's Flow Event runtime.
     *
     * The document identity and EventSubscriber are supplied by the host; this View does not create
     * a second event bus or publish speculative edits. The callback receives only committed,
     * immutable document transitions. Collection is structured under this editor's lifecycle and
     * is cancelled automatically by [release].
     */
    fun observeDocumentChanges(
        documentId: DocumentId,
        subscriber: EventSubscriber,
        options: SubscriptionOptions<DocumentChange> = SubscriptionOptions(),
        onChange: suspend (DocumentChange) -> Unit,
    ): SubscriptionHandle {
        check(!released.get()) { "ZeroEditor has already been released" }
        return EditorChangeSubscriber(subscriber).subscribeIn(
            documentId = documentId,
            ownerScope = lifecycleScope,
            options = options,
        ) { envelope ->
            if (!released.get()) onChange(envelope.payload)
        }
    }

    fun getSelectedText(): String? {
        if (!isTextSelected) return null
        val start = cursorRange.startIndex
        val end = cursorRange.endIndex
        if (start < 0 || end < start || end > text.length) return null
        return text.substring(start, end)
    }

    fun isUrlSelected(): Boolean {
        val selectedLength = cursorRange.endIndex - cursorRange.startIndex
        if (selectedLength !in 1..MAX_URL_LENGTH) return false
        val selectedText = getSelectedText() ?: return false
        return URL_REGEX.matches(selectedText)
    }

    /**
     * Prioritizes URI selection over the default word-boundary behavior. The scan is bounded so
     * long pasted tokens cannot trigger unbounded regular-expression work during a long press.
     */
    override fun getWordRange(line: Int, column: Int, useIcu: Boolean): TextRange? {
        if (line < 0 || line >= text.lineCount) return super.getWordRange(line, column, useIcu)
        val bounds = findUriBounds(text.getLine(line), column)
        if (bounds != null) {
            return TextRange(CharPosition(line, bounds.first), CharPosition(line, bounds.last + 1))
        }
        return super.getWordRange(line, column, useIcu)
    }

    fun hasFormatter(): Boolean {
        val formatter = formatterProvider?.getFormatter(this) ?: editorLanguage.formatter
        return formatter !== EmptyLanguage.EmptyFormatter.INSTANCE
    }

    /**
     * Installs a Host keyboard fallback invoked only after Sora's native onKeyDown handler declines
     * an event. This keeps editor-native typing and shortcuts at higher priority.
     */
    fun setHostKeyEventHandler(handler: ((KeyEvent) -> Boolean)?) {
        check(!released.get()) { "ZeroEditor has already been released" }
        hostKeyEventHandler = handler
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (super.onKeyDown(keyCode, event)) return true
        return hostKeyEventHandler?.invoke(event) == true
    }

    /** Installs an observation-only pointer listener. Sora always receives the event first. */
    fun setPointerInputListener(listener: ZeroEditorPointerInputListener?) {
        check(!released.get()) { "ZeroEditor has already been released" }
        pointerInputListener = listener
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (released.get()) return false
        val handled = super.onTouchEvent(event)
        pointerInputListener?.onPointerEvent(this, event)
        return handled
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (released.get() || !multiCursorSettings.enabled || !multiCursorControllerDelegate.isInitialized()) {
            return
        }

        val controller = multiCursorControllerDelegate.value
        val selections = controller.selectionRanges(text).orEmpty().filter { it.cursorId != null }
        val cursors = controller.snapshot()
        if (selections.isEmpty() && cursors.isEmpty()) return

        val rowHeight = getRowHeight().toFloat()
        val selectionColor = getColorScheme().getColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND)
        secondarySelectionPaint.color = selectionColor
        secondarySelectionPaint.alpha = (Color.alpha(selectionColor) * SECONDARY_SELECTION_ALPHA).toInt()
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        selections.forEach { selection ->
            val start = text.indexer.getCharPosition(selection.startIndex)
            val end = text.indexer.getCharPosition(selection.endIndex)
            for (line in start.line..end.line) {
                val startColumn = if (line == start.line) start.column else 0
                val endColumn = if (line == end.line) end.column else text.getColumnCount(line)
                if (endColumn <= startColumn) continue
                val firstX = getCharOffsetX(line, startColumn)
                val lastX = getCharOffsetX(line, endColumn)
                val top = getCharOffsetY(line, startColumn)
                if (!firstX.isFinite() || !lastX.isFinite() || !top.isFinite()) continue
                val left = minOf(firstX, lastX)
                val right = maxOf(firstX, lastX).coerceAtLeast(left + getDpUnit())
                val bottom = top + rowHeight
                if (bottom < 0f || top > height.toFloat()) continue
                canvas.drawRect(left, top, right, bottom, secondarySelectionPaint)
            }
        }

        secondaryCursorPaint.color = getColorScheme().getColor(EditorColorScheme.SELECTION_INSERT)
        secondaryCursorPaint.strokeWidth = (getDpUnit() * SECONDARY_CURSOR_STROKE_WIDTH_DP).coerceAtLeast(1f)
        val inset = getDpUnit() * SECONDARY_CURSOR_VERTICAL_INSET_DP
        cursors.forEach { cursor ->
            val x = getCharOffsetX(cursor.line, cursor.column)
            val top = getCharOffsetY(cursor.line, cursor.column)
            val bottom = top + rowHeight
            if (!x.isFinite() || !top.isFinite() || !bottom.isFinite()) return@forEach
            if (x < 0f || x > width.toFloat() || bottom < 0f || top > height.toFloat()) return@forEach

            val lineTop = (top + inset).coerceAtMost(bottom)
            val lineBottom = (bottom - inset).coerceAtLeast(lineTop)
            canvas.drawLine(x, lineTop, x, lineBottom, secondaryCursorPaint)
        }
        canvas.restore()
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        lifecycleScope.cancel()
        disposeFoldingSubscription?.invoke()
        disposeFoldingSubscription = null
        if (foldingGutterDelegate.isInitialized()) foldingGutterDelegate.value.close()
        pointerInputListener = null
        hostKeyEventHandler = null
        zeroTextActionWindow?.clearActions()
        zeroTextActionWindow = null
        colorPreviewProvider?.dispose()
        colorPreviewProvider = null
        if (searchControllerDelegate.isInitialized()) searchControllerDelegate.value.stop()
        if (bookmarksDelegate.isInitialized()) bookmarksDelegate.value.close()
        if (gitLineMarkersDelegate.isInitialized()) gitLineMarkersDelegate.value.close()
        if (diagnosticsDelegate.isInitialized()) diagnosticsDelegate.value.close()
        commandRegistry.close()
        if (multiCursorControllerDelegate.isInitialized()) multiCursorControllerDelegate.value.close()
        if (intelligentFeaturesDelegate.isInitialized()) {
            intelligentFeaturesDelegate.value.close()
        }
        if (snippetsDelegate.isInitialized()) snippetsDelegate.value.cancel()
        super.release()
    }

    private fun findUriBounds(line: CharSequence, column: Int): IntRange? {
        if (column !in line.indices || !isUriCharacter(line[column])) return null

        var runStart = column
        while (runStart > 0 && isUriCharacter(line[runStart - 1])) runStart--

        var runEnd = column + 1
        while (runEnd < line.length && isUriCharacter(line[runEnd])) runEnd++

        if (runEnd - runStart > MAX_URI_CANDIDATE_LENGTH) return null

        val matcher = URI_REGEX.toPattern().matcher(line)
        var searchFrom = runStart
        while (searchFrom < runEnd) {
            val colon = line.indexOf(':', searchFrom)
            if (colon < 0 || colon >= runEnd) return null

            val start = findSchemeStart(line, colon, searchFrom)
            if (start > column) return null

            if (start < colon && runEnd - start <= MAX_URI_CANDIDATE_LENGTH) {
                val matchedEnd = matchEnd(matcher, start, runEnd)
                if (matchedEnd > start) {
                    val end = trimTrailingPunctuation(line, start, matchedEnd)
                    if (column in start until end) return start until end
                    searchFrom = matchedEnd
                    continue
                }
            }
            searchFrom = colon + 1
        }
        return null
    }

    private fun trimTrailingPunctuation(line: CharSequence, start: Int, end: Int): Int {
        var result = end
        while (result > start) {
            val shouldTrim =
                when (line[result - 1]) {
                    '.', ',', ';', '!', '?', '\'', '*' -> true
                    ')' -> hasUnbalancedClosingParenthesis(line, start, result)
                    else -> false
                }
            if (!shouldTrim) break
            result--
        }
        return result
    }

    private fun hasUnbalancedClosingParenthesis(line: CharSequence, start: Int, end: Int): Boolean {
        var depth = 0
        for (index in start until end) {
            when (line[index]) {
                '(' -> depth++
                ')' -> depth--
            }
        }
        return depth < 0
    }

    private fun findSchemeStart(line: CharSequence, colon: Int, lowerBound: Int): Int {
        var start = colon
        while (start > lowerBound && isSchemeCharacter(line[start - 1])) start--
        return start
    }

    private fun isSchemeCharacter(character: Char): Boolean =
        character in 'a'..'z' || character in '0'..'9' || character == '+' || character == '.' || character == '-'

    private fun matchEnd(matcher: Matcher, start: Int, limit: Int): Int =
        runCatching {
            matcher.region(start, limit)
            if (matcher.lookingAt()) matcher.end() else -1
        }.getOrDefault(-1)

    private fun isUriCharacter(character: Char): Boolean =
        !character.isWhitespace() &&
            !character.isISOControl() &&
            character !in "\"<>\\^`|{}[]"

    companion object {
        private const val SECONDARY_CURSOR_STROKE_WIDTH_DP = 1.6f
        private const val SECONDARY_SELECTION_ALPHA = 0.55f
        private const val SECONDARY_CURSOR_VERTICAL_INSET_DP = 2f
        private const val MAX_URI_CANDIDATE_LENGTH = 1024
        private const val MAX_URL_LENGTH = 4096

        private val URI_REGEX =
            Regex(
                "([a-z0-9+.-]+):(?:\\/\\/(?:((?:[a-z0-9-._~!\\$&'()*+,;=:]|%[0-9A-F]{2})*)@)?((?:[a-z0-9-._~!\\$&'()*+,;=]|%[0-9A-F]{2})*)(?::(\\d*))?(\\/(?:[a-z0-9-._~!\\$&'()*+,;=:@/]|%[0-9A-F]{2})*)?|(\\/?(?:[a-z0-9-._~!\\$&'()*+,;=:@]|%[0-9A-F]{2})+(?:[a-z0-9-._~!\\$&'()*+,;=:@/]|%[0-9A-F]{2})*)?)(?:\\?((?:[a-z0-9-._~!\\$&'()*+,;=:/?@]|%[0-9A-F]{2})*))?(?:#((?:[a-z0-9-._~!\\$&'()*+,;=:/?@]|%[0-9A-F]{2})*))?"
            )

        private val URL_REGEX =
            Regex(
                "(?i)https?:\\/\\/(www\\.)?[-a-zA-Z0-9@:%._\\+~#=]{1,256}\\.[a-zA-Z0-9()]{1,6}\\b([-a-zA-Z0-9@:%_\\+.~#?&/=]*)"
            )
    }
}

enum class ZeroEditorLineEnding(val separator: LineSeparator) {
    LF(LineSeparator.LF),
    CR(LineSeparator.CR),
    CRLF(LineSeparator.CRLF),
}

enum class ZeroEditorInputBehavior {
    NO_SUGGESTIONS,
    SUGGESTIONS,
    SUGGESTIONS_AUTOCORRECT,}

enum class ZeroEditorIndentStyle {
    TABS,
    SPACES,
}

/** Immutable settings snapshot. The host settings repository owns persistence and supplies snapshots. */data class ZeroEditorSettings(
    val tabSize: Int = 4,
    val fastDeletion: Boolean = true,
    val stickyScroll: Boolean = false,
    val useIcuWordSelection: Boolean = true,
    val selectCompletionOnEnter: Boolean = true,
    /** Enables Sora native paired bracket and quote insertion/surround behavior. */
    val autoClosingBrackets: Boolean = true,
    /** Enables Sora native indentation when committing a line break. */
    val autoIndent: Boolean = true,
    val showMinimap: Boolean = false,
    val pinLineNumbers: Boolean = false,
    val showLineNumbers: Boolean = true,
    val cursorAnimation: Boolean = true,
    val textSizeSp: Float = 14f,
    val wordWrap: Boolean = false,
    val lineSpacingMultiplier: Float = 1f,
    val disableSoftKeyboardWithHardwareKeyboard: Boolean = true,
    val lineEnding: ZeroEditorLineEnding = ZeroEditorLineEnding.LF,
    val insertFinalNewline: Boolean = false,
    val trimTrailingWhitespace: Boolean = false,
    val renderWhitespace: Boolean = false,
    val diagnosticWaveLength: Float = 8f,
    val diagnosticWaveWidth: Float = 1.5f,
    val diagnosticWaveAmplitude: Float = 2f,
    val minimumScalableTextSizeSp: Float = 6f,
    val maximumScalableTextSizeSp: Float = 100f,
    val lineNumberMarginLeftPx: Float = 9f,
    val ensureSearchOccurrenceVisible: Boolean = true,
    val ligaturesEnabled: Boolean? = null,
    val fontFeatureSettings: String? = null,
    val highlightCurrentLine: Boolean? = null,
    val highlightCurrentBlock: Boolean? = null,
    val stickyTextSelection: Boolean? = null,
    val highlightBracketPairs: Boolean? = null,
    val lineNumberPanelEnabled: Boolean? = null,
    val horizontalScrollbarEnabled: Boolean? = null,
    val verticalScrollbarEnabled: Boolean? = null,
    val cursorBlinkPeriodMillis: Int? = null,
    val verticalExtraSpaceFactor: Float? = null,
    val dividerMarginLeftPx: Float? = null,
    val dividerMarginRightPx: Float? = null,
    val inputBehavior: ZeroEditorInputBehavior = ZeroEditorInputBehavior.SUGGESTIONS,
    val multiCursor: ZeroEditorMultiCursorSettings = ZeroEditorMultiCursorSettings(),
)

data class ZeroEditorConfig(
    val indentStyle: ZeroEditorIndentStyle? = null,
    val indentSize: Int? = null,
    val tabWidth: Int? = null,
    val endOfLine: ZeroEditorLineEnding? = null,
    val insertFinalNewline: Boolean? = null,
    val trimTrailingWhitespace: Boolean? = null,
)

interface ZeroEditorConfigurableLanguage {
    fun applyIndentation(useTabs: Boolean, tabSize: Int)
}

data class ZeroEditorGitColors(
    val added: Int = 0xFF2E7D32.toInt(),
    val modified: Int = 0xFF1565C0.toInt(),
    val deleted: Int = 0xFFC62828.toInt(),
    val conflicted: Int = 0xFFEF6C00.toInt(),
)

data class ZeroEditorThemeColors(
    val isDarkMode: Boolean,
    val editorSurface: Int,
    val surfaceContainer: Int,
    val highSurfaceContainer: Int,
    val highestSurfaceContainer: Int,
    val onSurface: Int,
    val primary: Int,
    val selectionBackground: Int,
    val selectionHandle: Int,
    val gutter: Int,
    val currentLine: Int,
    val divider: Int,
    val error: Int,
    val warning: Int,
    val git: ZeroEditorGitColors,
)

/** Per-instance Sora theme. */
private class ZeroEditorColorScheme(isDark: Boolean) : EditorColorScheme(isDark)