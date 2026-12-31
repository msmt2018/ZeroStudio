package com.zerostudio.idea.editorcore.compose

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.input.EditorInputEvent
import com.zerostudio.idea.editor.api.input.EditorInputResult
import com.zerostudio.idea.editor.api.input.KeyAction
import com.zerostudio.idea.editor.api.input.KeyStroke
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.presentation.layout.TextLayoutEngine
import com.zerostudio.idea.editor.presentation.rendering.DecorationSourceSnapshot
import com.zerostudio.idea.editor.presentation.rendering.DecorationStore
import com.zerostudio.idea.editor.presentation.rendering.EditorCaretRequest
import com.zerostudio.idea.editor.presentation.rendering.EditorCaretShape
import com.zerostudio.idea.editor.presentation.rendering.EditorDecorationFrameAssembler
import com.zerostudio.idea.editor.presentation.rendering.EditorDecorationPaintStyle
import com.zerostudio.idea.editor.presentation.rendering.EditorDecorationStyle
import com.zerostudio.idea.editor.presentation.rendering.EditorDocumentRenderBinding
import com.zerostudio.idea.editor.presentation.rendering.EditorDrawFrameAssembler
import com.zerostudio.idea.editor.presentation.rendering.EditorDrawTextStyle
import com.zerostudio.idea.editor.presentation.rendering.EditorRenderFramePipeline
import com.zerostudio.idea.editor.presentation.rendering.EditorRenderFramePreparer
import com.zerostudio.idea.editor.presentation.rendering.EditorRenderSurface
import com.zerostudio.idea.editor.presentation.rendering.EditorRenderViewport
import com.zerostudio.idea.editor.presentation.rendering.EditorSelectionAnchorGeometryMapper
import com.zerostudio.idea.editor.presentation.rendering.EditorSelectionRequest
import com.zerostudio.idea.editor.presentation.rendering.EditorSurfaceRenderer
import com.zerostudio.idea.editor.presentation.rendering.rememberEditorRenderFrameState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** Visual palette used by [ZeroCodeEditor] (pure ARGB integers for DrawScope efficiency). */
data class ZeroCodeEditorColors(
  val backgroundArgb: Int = 0xFF1E1F22.toInt(),
  val gutterBackgroundArgb: Int = 0xFF2B2D30.toInt(),
  val textArgb: Int = 0xFFBCBEC4.toInt(),
  val lineNumberArgb: Int = 0xFF6F737A.toInt(),
  val caretArgb: Int = 0xFFCED0D6.toInt(),
  val selectionArgb: Int = 0x55214283,
  val searchMatchArgb: Int = 0x6632593D,
  val currentSearchMatchArgb: Int = 0x995B7A3B.toInt(),
)

/**
 * Native Jetpack Compose code/text editor connected directly to:
 * - authoritative [com.zerostudio.idea.editor.api.document.EditorDocument] (Piece Tree),
 * - [com.zerostudio.idea.editorcore.runtime.DefaultEditorSession] & command/input pipeline,
 * - [TextLayoutEngine] & [EditorRenderSurface].
 *
 * Uses bounded visible-line snapshot reads, compensates `gutterWidthPx` so line numbers never
 * clip code, renders search-match decorations via `DecorationStore`, and publishes root-local
 * selection bounds to `state.selectionAnchorState` when [actionContext] is supplied.
 */
@Composable
fun ZeroCodeEditor(
  state: ZeroCodeEditorState,
  modifier: Modifier = Modifier,
  colors: ZeroCodeEditorColors = ZeroCodeEditorColors(),
  fontFamily: FontFamily = FontFamily.Monospace,
  actionContext: ActionContext? = null,
) {
  val density = LocalDensity.current
  val scope = rememberCoroutineScope()
  val textMeasurer = rememberTextMeasurer()
  val focusRequester = remember { FocusRequester() }
  val editorState by state.session.stateFlow.collectAsState()
  val configuration = editorState.configuration

  var viewportSize by remember { mutableStateOf(IntSize.Zero) }
  var rootOrigin by remember { mutableStateOf(Offset.Zero) }
  var caretVisible by remember { mutableStateOf(true) }
  var latestLayout by remember(state.document.id) { mutableStateOf<EditorLayoutSnapshot?>(null) }
  var imeView by remember { mutableStateOf<ZeroEditorImeAnchorView?>(null) }
  var decorationGeneration by remember { mutableLongStateOf(1L) }
  var geometryRevision by remember { mutableLongStateOf(1L) }

  val pipeline = remember { EditorRenderFramePipeline(requestFrame = {}) }
  val surfaceRenderer = remember(textMeasurer) { EditorSurfaceRenderer() }
  val anchorMapper = remember { EditorSelectionAnchorGeometryMapper() }
  val renderSession = remember(pipeline, state.document.id) {
    pipeline.attach(state.document.id)
  }
  val frameState = rememberEditorRenderFrameState(pipeline, renderSession)

  val fontSizePx = with(density) { configuration.fontSizeSp.sp.toPx() }
  val lineHeightPx = fontSizePx * 1.45f * configuration.lineHeightMultiplier
  val gutterWidthPx = if (configuration.showLineNumbers) {
    with(density) { 52.dp.toPx() }
  } else {
    0f
  }
  val gutterFontSizePx = with(density) {
    (configuration.fontSizeSp * 0.85f).coerceAtLeast(10f).sp.toPx()
  }

  val layoutEngine = remember(state.document.id, textMeasurer, fontFamily, configuration.fontSizeSp) {
    TextLayoutEngine(
      textMeasurer = textMeasurer,
      baseTextStyle = TextStyle(fontFamily = fontFamily),
    )
  }
  val decorationAssembler = remember(colors) {
    EditorDecorationFrameAssembler(
      styleResolver = { entry ->
        val bg = when (entry.decoration.kind) {
          DecorationKind.CURRENT_SEARCH_MATCH -> colors.currentSearchMatchArgb
          DecorationKind.SEARCH_MATCH -> colors.searchMatchArgb
          else -> null
        } ?: return@EditorDecorationFrameAssembler null
        EditorDecorationPaintStyle(
          style = EditorDecorationStyle.BACKGROUND,
          colorArgb = bg,
          backgroundArgb = bg,
        )
      },
    )
  }
  val frameAssembler = remember(colors, fontSizePx, decorationAssembler) {
    EditorDrawFrameAssembler(
      textStyleResolver = {
        EditorDrawTextStyle(
          colorArgb = colors.textArgb,
          fontSizePx = fontSizePx,
        )
      },
      decorationFrameAssembler = decorationAssembler,
    )
  }
  val preparer = remember(state, layoutEngine, frameAssembler, pipeline) {
    EditorRenderFramePreparer(
      document = state.document,
      layoutEngine = layoutEngine,
      frameAssembler = frameAssembler,
      pipeline = pipeline,
      decorationSnapshotProvider = { docId, docVersion ->
        val decorations = state.searchDecorationsFor(docVersion)
        if (decorations.isEmpty()) {
          null
        } else {
          DecorationStore(docId, docVersion).apply {
            replace(
              DecorationSourceSnapshot(
                sourceId = "search",
                documentId = docId,
                documentVersion = docVersion,
                generation = decorationGeneration++,
                decorations = decorations,
              ),
            )
          }.snapshot()
        }
      },
    )
  }

  DisposableEffect(state.document, pipeline, renderSession) {
    val binding = EditorDocumentRenderBinding.bind(
      document = state.document,
      pipeline = pipeline,
      session = renderSession,
    )
    onDispose {
      binding.close()
      pipeline.detach(renderSession)
    }
  }

  // Caret blink loop (runs only while focused and blinking is enabled).
  LaunchedEffect(editorState.isFocused, editorState.cursor, configuration.cursorBlinkEnabled) {
    caretVisible = true
    if (!editorState.isFocused || !configuration.cursorBlinkEnabled) return@LaunchedEffect
    while (true) {
      delay(530L)
      caretVisible = !caretVisible
    }
  }

  // Single-snapshot layout + frame preparation + floating toolbar anchor publication.
  LaunchedEffect(
    editorState.documentVersion,
    editorState.cursor,
    editorState.configuration,
    editorState.isFocused,
    state.verticalScrollPx,
    state.horizontalScrollPx,
    state.searchMatches,
    state.currentSearchIndex,
    viewportSize,
    rootOrigin,
    caretVisible,
    colors,
    actionContext,
  ) {
    if (viewportSize.width <= 0 || viewportSize.height <= 0) return@LaunchedEffect
    val viewportWidthPx = viewportSize.width.toFloat()
    val viewportHeightPx = viewportSize.height.toFloat()
    val contentWidthPx = (viewportWidthPx - gutterWidthPx).coerceAtLeast(1f)

    val snapshot = state.document.snapshot()
    val layout = try {
      val maxScrollY = ((snapshot.lineCount - 1L).coerceAtLeast(0L) * lineHeightPx).coerceAtLeast(0f)
      val clampedScrollY = state.verticalScrollPx.coerceIn(0f, maxScrollY)
      if (clampedScrollY != state.verticalScrollPx) state.verticalScrollPx = clampedScrollY

      val firstLine = (clampedScrollY / lineHeightPx).toLong()
        .coerceIn(0L, maxOf(0L, snapshot.lineCount - 1L))
      val subLineOffsetPx = clampedScrollY - (firstLine * lineHeightPx)
      val visibleLinesCount = ceil((viewportHeightPx + subLineOffsetPx) / lineHeightPx).toInt() + 1
      val lastLine = (firstLine + visibleLinesCount.toLong() - 1L)
        .coerceAtMost(snapshot.lineCount - 1L)

      val startOffset = snapshot.offsetAt(
        TextCoordinate(firstLine, 0L, TextCoordinateEncoding.UTF16),
      )
      val endOffset = if (lastLine + 1L < snapshot.lineCount) {
        snapshot.offsetAt(TextCoordinate(lastLine + 1L, 0L, TextCoordinateEncoding.UTF16))
      } else {
        TextOffset(snapshot.byteLength)
      }
      val visibleRange = TextRange(startOffset, endOffset)
      val constraints = EditorLayoutConstraints(
        widthPx = contentWidthPx,
        heightPx = viewportHeightPx + subLineOffsetPx + lineHeightPx,
        density = density.density,
        fontSizePx = fontSizePx,
        lineHeightPx = lineHeightPx,
        tabWidth = configuration.tabWidth,
        wordWrap = configuration.wordWrap,
        horizontalScrollPx = if (configuration.wordWrap) 0f else state.horizontalScrollPx,
      )
      layoutEngine.layout(snapshot, visibleRange, constraints)
        .translateForViewport(gutterWidthPx, -subLineOffsetPx)
    } finally {
      snapshot.close()
    }

    latestLayout = layout
    pipeline.invalidate(renderSession)

    val selections = editorState.cursor.cursors
      .filterNot { it.isCollapsed }
      .map { cursor ->
        EditorSelectionRequest(
          documentVersion = layout.documentVersion,
          range = cursor.range,
          colorArgb = colors.selectionArgb,
        )
      }
    val carets = editorState.cursor.cursors.map { cursor ->
      EditorCaretRequest(
        documentVersion = layout.documentVersion,
        offset = cursor.caret,
        colorArgb = colors.caretArgb,
        widthPx = with(density) { 2.dp.toPx() },
        shape = EditorCaretShape.BAR,
        affinity = HitTestAffinity.AFTER,
        visible = caretVisible && editorState.isFocused,
      )
    }
    val viewport = EditorRenderViewport(
      widthPx = viewportWidthPx,
      heightPx = viewportHeightPx,
      gutterWidthPx = gutterWidthPx,
      backgroundArgb = colors.backgroundArgb,
      gutterBackgroundArgb = colors.gutterBackgroundArgb,
      lineNumberArgb = colors.lineNumberArgb,
      gutterFontSizePx = gutterFontSizePx,
      gutterHorizontalPaddingPx = with(density) { 6.dp.toPx() },
      gutterMarkerRadiusPx = with(density) { 4.dp.toPx() },
      gutterMarkerGapPx = with(density) { 2.dp.toPx() },
    )

    preparer.prepare(
      session = renderSession,
      visibleRange = layout.visibleRange,
      constraints = EditorLayoutConstraints(
        widthPx = contentWidthPx,
        heightPx = viewportHeightPx,
        density = density.density,
        fontSizePx = fontSizePx,
        lineHeightPx = lineHeightPx,
        tabWidth = configuration.tabWidth,
        wordWrap = configuration.wordWrap,
        horizontalScrollPx = if (configuration.wordWrap) 0f else state.horizontalScrollPx,
      ),
      viewport = viewport,
      selections = selections,
      carets = carets,
      reusableLayout = layout,
    )

    // Publish root-local selection anchor bounds for EditorFloatingSelectionToolbar when bound.
    val currentContext = actionContext
    if (currentContext != null) {
      val primarySelection = editorState.cursor.primary.range
      val bounds = if (primarySelection.isEmpty) {
        null
      } else {
        anchorMapper.mapPrimarySelectionBounds(
          layout = layout,
          documentId = state.document.id,
          documentVersion = layout.documentVersion,
          selection = primarySelection,
          viewportOriginInRoot = rootOrigin,
          gutterWidthPx = gutterWidthPx,
          viewportWidthPx = viewportWidthPx,
          viewportHeightPx = viewportHeightPx,
        )
      }
      state.selectionAnchorState.publish(currentContext, bounds, geometryRevision++)
    }
  }

  val verticalScrollState = rememberScrollableState { delta ->
    val maxScrollY = ((state.document.lineCount - 1L).coerceAtLeast(0L) * lineHeightPx).coerceAtLeast(0f)
    val previous = state.verticalScrollPx
    val next = (previous - delta).coerceIn(0f, maxScrollY)
    state.verticalScrollPx = next
    previous - next
  }

  val horizontalScrollState = rememberScrollableState { delta ->
    if (configuration.wordWrap) return@rememberScrollableState 0f
    val maxScrollX = maxOf(
      0f,
      (latestLayout?.contentWidthPx ?: 0f) - (viewportSize.width - gutterWidthPx),
    )
    val previous = state.horizontalScrollPx
    val next = (previous - delta).coerceIn(0f, maxScrollX)
    state.horizontalScrollPx = next
    previous - next
  }

  Box(
    modifier = modifier
      .onGloballyPositioned { coordinates -> rootOrigin = coordinates.positionInRoot() }
      .onSizeChanged { viewportSize = it }
      .focusRequester(focusRequester)
      .onFocusChanged { focusState ->
        state.session.updateInteractionState(isFocused = focusState.isFocused)
        if (focusState.isFocused) imeView?.showKeyboard()
      }
      .focusable()
      .scrollable(verticalScrollState, Orientation.Vertical)
      .scrollable(horizontalScrollState, Orientation.Horizontal)
      .pointerInput(layoutEngine, latestLayout, state) {
        detectTapGestures(
          onTap = { tapOffset ->
            focusRequester.requestFocus()
            imeView?.showKeyboard()
            val layout = latestLayout ?: return@detectTapGestures
            val hit = layoutEngine.hitTest(layout, tapOffset.x, tapOffset.y) ?: return@detectTapGestures
            scope.launch {
              state.execute(EditorCommand.MoveCursor(hit.offset, extendSelection = false))
            }
          },
          onDoubleTap = { tapOffset ->
            focusRequester.requestFocus()
            val layout = latestLayout ?: return@detectTapGestures
            val hit = layoutEngine.hitTest(layout, tapOffset.x, tapOffset.y) ?: return@detectTapGestures
            scope.launch {
              state.execute(EditorCommand.MoveCursor(hit.offset, extendSelection = false))
              state.execute(AdvancedEditorCommand.SelectWord)
            }
          },
          onLongPress = { pressOffset ->
            focusRequester.requestFocus()
            val layout = latestLayout ?: return@detectTapGestures
            val hit = layoutEngine.hitTest(layout, pressOffset.x, pressOffset.y) ?: return@detectTapGestures
            scope.launch {
              state.execute(EditorCommand.MoveCursor(hit.offset, extendSelection = false))
              state.execute(AdvancedEditorCommand.SelectWord)
            }
          },
        )
      }
      .onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        val native = event.nativeKeyEvent
        val modifiers = buildSet {
          if (event.isCtrlPressed) add(KeyModifier.CTRL)
          if (event.isMetaPressed) add(KeyModifier.META)
          if (event.isShiftPressed) add(KeyModifier.SHIFT)
        }
        val codePoint = event.utf16CodePoint
        scope.launch {
          val handled = state.inputHandler.dispatch(
            EditorInputEvent.Key(
              KeyStroke(
                keyCode = native.keyCode,
                scanCode = native.scanCode,
                modifiers = modifiers,
                action = KeyAction.DOWN,
                repeatCount = native.repeatCount,
              ),
            ),
          )
          if (handled == EditorInputResult.NotHandled &&
            codePoint >= 32 && !event.isCtrlPressed && !event.isMetaPressed
          ) {
            state.inputHandler.dispatch(
              EditorInputEvent.CommitText(String(Character.toChars(codePoint))),
            )
          }
        }
        true
      },
  ) {
    EditorRenderSurface(
      frame = frameState.value.frame,
      modifier = Modifier.fillMaxSize(),
      textMeasurer = textMeasurer,
      renderer = surfaceRenderer,
    )

    // Invisible 0x0 Android InputConnection bridge for soft keyboards / CJK IME composing.
    AndroidView(
      modifier = Modifier.size(0.dp),
      factory = { context ->
        ZeroEditorImeAnchorView(context, state, scope).also { imeView = it }
      },
      update = { view -> view.bind(state, scope) },
      onRelease = { view ->
        if (imeView === view) imeView = null
      },
    )
  }
}

private fun EditorLayoutSnapshot.translateForViewport(
  offsetXPx: Float,
  offsetYPx: Float,
): EditorLayoutSnapshot = copy(
  visualLines = visualLines.map { line ->
    VisualLineLayout(
      logicalLine = line.logicalLine,
      fragmentIndex = line.fragmentIndex,
      documentRange = line.documentRange,
      topPx = line.topPx + offsetYPx,
      bottomPx = line.bottomPx + offsetYPx,
      baselinePx = line.baselinePx + offsetYPx,
      runs = line.runs.map { run ->
        run.copy(
          xStartPx = run.xStartPx + offsetXPx,
          xEndPx = run.xEndPx + offsetXPx,
          baselinePx = run.baselinePx + offsetYPx,
        )
      },
      isFoldPlaceholder = line.isFoldPlaceholder,
      caretStops = line.caretStops.map { stop ->
        stop.copy(xPx = stop.xPx + offsetXPx)
      },
    )
  },
)

private class ZeroEditorImeAnchorView(
  context: Context,
  private var state: ZeroCodeEditorState,
  private var scope: CoroutineScope,
) : View(context) {
  init {
    isFocusable = true
    isFocusableInTouchMode = true
  }

  fun bind(nextState: ZeroCodeEditorState, nextScope: CoroutineScope) {
    state = nextState
    scope = nextScope
  }

  fun showKeyboard() {
    requestFocus()
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
  }

  override fun onCheckIsTextEditor(): Boolean = true

  override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
    outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
      InputType.TYPE_TEXT_FLAG_MULTI_LINE or
      InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
    return object : BaseInputConnection(this, false) {
      override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val value = text?.toString() ?: return true
        scope.launch {
          state.inputHandler.dispatch(EditorInputEvent.CommitText(value, newCursorPosition))
        }
        return true
      }

      override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val value = text?.toString().orEmpty()
        scope.launch {
          state.inputHandler.dispatch(EditorInputEvent.SetComposingText(value, newCursorPosition))
        }
        return true
      }

      override fun finishComposingText(): Boolean {
        scope.launch { state.inputHandler.dispatch(EditorInputEvent.FinishComposingText) }
        return true
      }

      override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val before = beforeLength.coerceAtLeast(0)
        val after = afterLength.coerceAtLeast(0)
        scope.launch {
          state.inputHandler.dispatch(EditorInputEvent.DeleteSurroundingText(before, after))
        }
        return true
      }

      override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val modifiers = buildSet {
          if (event.isCtrlPressed) add(KeyModifier.CTRL)
          if (event.isMetaPressed) add(KeyModifier.META)
          if (event.isShiftPressed) add(KeyModifier.SHIFT)
        }
        scope.launch {
          val result = state.inputHandler.dispatch(
            EditorInputEvent.Key(
              KeyStroke(
                keyCode = event.keyCode,
                scanCode = event.scanCode,
                modifiers = modifiers,
                action = KeyAction.DOWN,
                repeatCount = event.repeatCount,
              ),
            ),
          )
          if (result == EditorInputResult.NotHandled && event.unicodeChar >= 32) {
            state.inputHandler.dispatch(
              EditorInputEvent.CommitText(String(Character.toChars(event.unicodeChar))),
            )
          }
        }
        return true
      }
    }
  }
}