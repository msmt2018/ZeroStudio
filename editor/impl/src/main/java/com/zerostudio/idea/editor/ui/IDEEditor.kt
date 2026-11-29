/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.editor.ui

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import com.blankj.utilcode.util.FileUtils
import com.blankj.utilcode.util.SizeUtils
import com.zerostudio.idea.editor.R.string
import com.zerostudio.idea.editor.adapters.CompletionListAdapter
import com.zerostudio.idea.editor.api.IEditor
import com.zerostudio.idea.editor.language.IDELanguage
import com.zerostudio.idea.editor.language.cpp.CppLanguage
import com.zerostudio.idea.editor.language.groovy.GroovyLanguage
import com.zerostudio.idea.editor.language.treesitter.TreeSitterLanguage
import com.zerostudio.idea.editor.language.treesitter.TreeSitterLanguageProvider
import com.zerostudio.idea.editor.schemes.IDEColorScheme
import com.zerostudio.idea.editor.schemes.IDEColorSchemeProvider
import com.zerostudio.idea.editor.snippets.AbstractSnippetVariableResolver
import com.zerostudio.idea.editor.snippets.FileVariableResolver
import com.zerostudio.idea.editor.snippets.WorkspaceVariableResolver
import com.zerostudio.idea.editor.ui.gutter.BreakpointGutterDelegate
import com.zerostudio.idea.editor.ui.gutter.BreakpointGutterStates
import com.zerostudio.idea.eventbus.events.editor.ColorSchemeInvalidatedEvent
import com.zerostudio.idea.preferences.internal.EditorPreferences
import com.zerostudio.idea.syntax.colorschemes.DynamicColorScheme
import com.zerostudio.idea.syntax.colorschemes.SchemeAndroidIDE
import com.zerostudio.idea.tasks.cancelIfActive
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.text.UndoManager
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorRenderer
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.IDEEditorSearcher
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import io.github.rosemoe.sora.widget.component.EditorBuiltinComponent
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow
import java.io.File
import java.lang.reflect.Field
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.slf4j.LoggerFactory

/**
 * [CodeEditor] implementation for the IDE.
 *
 * @author Akash Yadav
 * @author android_zero
 */
open class IDEEditor
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
    private val editorFeatures: EditorFeatures = EditorFeatures(),
) : CodeEditor(context, attrs, defStyleAttr, defStyleRes), IEditor by editorFeatures {

  /**
   * A callback interface to notify the host (usually an Activity) about file modification status
   * changes.
   */
  interface ModificationCallback {
    fun onFileModified(file: File?)

    fun onFileSaved(file: File?)
  }

  @Suppress("PropertyName") internal var _file: File? = null

  private var _actionsMenu: EditorActionsMenu? = null

  private var mLastSaveHistoryIndex: Int = 0
  private var mUndoManagerField: Field? = null


  // ---- 断点列渲染委托 ----
  // 由 core/app 的 BreakpointGutterManager 设置, 桥接断点数据到 IDEEditorRenderer。
  // null 时不绘制断点列。
  @Volatile var breakpointGutterDelegate: BreakpointGutterDelegate? = null

  // 断点列手势检测器 (单击/长按)
  private val bpGutterGestureDetector: GestureDetector by lazy {
    GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
      override fun onSingleTapUp(e: MotionEvent): Boolean {
        val delegate = breakpointGutterDelegate ?: return false
        val renderer = getRenderer() as? IDEEditorRenderer ?: return false
        if (!renderer.isPointInBreakpointColumn(e.x)) return false
        val row = rowAtY(e.y)
        if (row < 0) return false
        val state = delegate.breakpointStateForLine(row)
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val screenX = loc[0] + e.x
        val screenY = loc[1] + e.y
        if (state != BreakpointGutterStates.NONE) {
          delegate.onGutterExistingClick(row, screenX, screenY)
        } else {
          delegate.onGutterClick(row, screenX, screenY)
        }
        return true
      }

      override fun onLongPress(e: MotionEvent) {
        val delegate = breakpointGutterDelegate ?: return
        val renderer = getRenderer() as? IDEEditorRenderer ?: return
        if (!renderer.isPointInBreakpointColumn(e.x)) return
        val row = rowAtY(e.y)
        if (row < 0) return
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val screenX = loc[0] + e.x
        val screenY = loc[1] + e.y
        delegate.onGutterLongClick(row, screenX, screenY)
      }

      override fun onDown(e: MotionEvent): Boolean = true
    })
  }

  /**
   * 覆写 [CodeEditor.onCreateRenderer] 返回 [IDEEditorRenderer]。
   *
   * IDEEditorRenderer 继承 EditorRenderer, 重写行号列绘制方法,
   * 把断点列直接绘制到编辑器 Canvas 上 (与行号 1:1 同步)。
   * 不修改 sora-editor 源码, 通过继承 + 重写实现。
   */
  override fun onCreateRenderer(): EditorRenderer {
    return IDEEditorRenderer(this) { breakpointGutterDelegate }
  }

  /**
   * 覆写 [CodeEditor.onTouchEvent] 拦截断点列区域的触摸事件。
   *
   * 如果触摸点落在断点列内, 交给 [bpGutterGestureDetector] 处理
   * (单击 = 添加/编辑断点, 长按 = 断点菜单), 不传递给编辑器。
   * 否则交给 [super.onTouchEvent] 正常处理 (光标移动、选择、滚动等)。
   */
  override fun onTouchEvent(event: MotionEvent): Boolean {
    val renderer = getRenderer() as? IDEEditorRenderer
    if (renderer != null && breakpointGutterDelegate != null) {
      val delegate = breakpointGutterDelegate!!
      if (delegate.currentFile() != null && renderer.isPointInBreakpointColumn(event.x)) {
        bpGutterGestureDetector.onTouchEvent(event)
        if (event.action == MotionEvent.ACTION_UP) {
          performClick()
        }
        return true
      }
    }
    return super.onTouchEvent(event)
  }

  /** 根据 Y 坐标计算对应的行号 (0-based)。 */
  private fun rowAtY(y: Float): Int {
    val rowHeight = rowHeight
    if (rowHeight <= 0f) return -1
    val firstRow = Math.max(0, firstVisibleRow)
    return firstRow + (y / rowHeight).toInt()
  }

  /**
   * The [CoroutineScope] for the editor. All the jobs in this scope are cancelled when the editor
   * is released.
   */
  val editorScope = CoroutineScope(Dispatchers.Default + CoroutineName("IDEEditor"))


  private var setupTsLanguageJob: Job? = null


  /** Whether the cursor position change animation is enabled for the editor. */
  var isEnsurePosAnimEnabled = true

  /** The text searcher for the editor. */
  lateinit var searcher: IDEEditorSearcher

  companion object {

    private const val SELECTION_CHANGE_DELAY = 500L

    internal val log = LoggerFactory.getLogger(IDEEditor::class.java)

    /** Create input type flags for the editor. */
    fun createInputTypeFlags(): Int {
      var flags =
          EditorInfo.TYPE_CLASS_TEXT or
              EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or
              EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
      if (EditorPreferences.visiblePasswordFlag) {
        flags = flags or EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
      }
      return flags
    }
  }

  init {
    run {
      editorFeatures.editor = this
      initEditor()
    }
  }

  /** Set the file for this editor. */
  fun setFile(file: File?) {
    if (isReleased) {
      return
    }

    this._file = file
  }

  override fun ensureWindowsDismissed() {
    if (_actionsMenu?.isShowing == true) {
      _actionsMenu?.dismiss()
    }
  }

  // not overridable!
  final override fun <T : EditorBuiltinComponent?> replaceComponent(
      clazz: Class<T>,
      replacement: T & Any,
  ) {
    super.replaceComponent(clazz, replacement)
  }

  // not overridable
  final override fun <T : EditorBuiltinComponent?> getComponent(clazz: Class<T>): T & Any {
    return super.getComponent(clazz)
  }

  override fun release() {
    ensureWindowsDismissed()

    if (isReleased) {
      return
    }

    super.release()

    snippetController.apply {
      (fileVariableResolver as? AbstractSnippetVariableResolver?)?.close()
      (workspaceVariableResolver as? AbstractSnippetVariableResolver?)?.close()

      fileVariableResolver = null
      workspaceVariableResolver = null
    }

    _actionsMenu?.destroy()

    _actionsMenu = null
    _file = null
    fileVersion = 0
    markUnmodified()

    editorFeatures.editor = null


    setupTsLanguageJob?.cancel(CancellationException("Editor is releasing resources."))

    if (editorScope.isActive) {
      editorScope.cancelIfActive("Editor is releasing resources.")
    }

    unregisterFromEventBusIfNeeded()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    registerToEventBusIfNeeded()
  }

  override fun onDetachedFromWindow() {
    unregisterFromEventBusIfNeeded()
    super.onDetachedFromWindow()
  }

  private fun registerToEventBusIfNeeded() {
    try {
      if (!EventBus.getDefault().isRegistered(this)) {
        EventBus.getDefault().register(this)
      }
    } catch (e: Exception) {
      log.debug("EventBus register failed", e)
    }
  }

  private fun unregisterFromEventBusIfNeeded() {
    try {
      if (EventBus.getDefault().isRegistered(this)) {
        EventBus.getDefault().unregister(this)
      }
    } catch (e: Exception) {
      log.debug("EventBus unregister failed", e)
    }
  }

  override fun getSearcher(): EditorSearcher {
    return this.searcher
  }

  override fun getExtraArguments(): Bundle {
    return super.getExtraArguments().apply { putString(IEditor.KEY_FILE, file?.absolutePath) }
  }

  override fun ensurePositionVisible(line: Int, column: Int, noAnimation: Boolean) {
    super.ensurePositionVisible(line, column, !isEnsurePosAnimEnabled || noAnimation)
  }

  override fun getTabWidth(): Int {
    return EditorPreferences.tabSize
  }

  override fun beginSearchMode() {
    throw UnsupportedOperationException(
        "Search ActionMode is not supported. Use CodeEditorView.beginSearch() instead."
    )
  }

  override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
    super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    if (!gainFocus) {
      ensureWindowsDismissed()
    }
  }

  fun markUnmodified() {
    if (isReleased || text == null) {
      return
    }
    mLastSaveHistoryIndex = getHistoryIndex(text.undoManager)
    (context as? ModificationCallback)?.onFileSaved(this.file)
  }

  fun markModified() {
    (context as? ModificationCallback)?.onFileModified(this.file)
  }

  override fun isModified(): Boolean {
    return if (isReleased || text == null) {
      false
    } else {
      getHistoryIndex(text.undoManager) != mLastSaveHistoryIndex
    }
  }

  /** Notify the language server that the file in this editor is about to be closed. */
  open fun notifyClose() {
    if (isReleased) {
      return
    }
    file
        ?: run {
          log.info("Cannot notify language server. File is null.")
          return
        }


    _actionsMenu?.unsubscribeEvents()

    ensureWindowsDismissed()
  }

  /** Called when this editor is selected and visible to the user. */
  /**
   * Called when the color scheme has been invalidated. This usually happens when the user reloads
   * the color schemes.
   */
  @Suppress("unused")
  @Subscribe(threadMode = ThreadMode.MAIN_ORDERED)
  open fun onColorSchemeInvalidated(event: ColorSchemeInvalidatedEvent?) {
    val file = file ?: return
    setupLanguage(file)
  }

  /**
   * Setup the editor language for the given [file]. This applies a proper [Language] and the color
   * scheme to the editor.
   */
  open fun setupLanguage(file: File?) {
    if (isReleased || file == null) {
      return
    }

    createLanguage(file) { language ->
      val extension = file.extension
      if (language is TreeSitterLanguage) {
        IDEColorSchemeProvider.readSchemeAsync(
            context = context,
            coroutineScope = editorScope,
            type = extension,
        ) { scheme ->
          applyTreeSitterLang(language, extension, scheme)
        }
      } else {
        setEditorLanguage(language)
      }
    }
  }

  /**
   * Applies the given [TreeSitterLanguage] and the [color scheme][scheme] for the given
   * [file type][type].
   */
  open fun applyTreeSitterLang(
      language: TreeSitterLanguage,
      type: String,
      scheme: SchemeAndroidIDE?,
  ) {
    applyTreeSitterLangInternal(language, type, scheme)
  }

  private fun applyTreeSitterLangInternal(
      language: TreeSitterLanguage,
      type: String,
      scheme: SchemeAndroidIDE?,
  ) {
    if (isReleased) {
      return
    }
    var finalScheme = scheme
    if (finalScheme == null) {
      log.error("Failed to read current color scheme, falling back to default.")
      finalScheme = SchemeAndroidIDE.newInstance(context)
    }

    if (finalScheme is IDEColorScheme) {
      language.setupWith(finalScheme)

      if (finalScheme.getLanguageScheme(type) == null) {
        log.warn("Color scheme does not support file type '{}'", type)
        // If specific language scheme not found, use default but keep the language instance
        // We might want to fallback to a basic syntax highlighter if needed
      }
    }

    if (finalScheme is DynamicColorScheme) {
      finalScheme.apply(context)
    }

    colorScheme = finalScheme!!
    setEditorLanguage(language)
  }

  private inline fun createLanguage(file: File, crossinline callback: (Language?) -> Unit) {
    // 1. Basic check
    if (!file.isFile) {
      return callback(EmptyLanguage())
    }

    // 2. TreeSitter Check
    if (TreeSitterLanguageProvider.hasTsLanguage(file)) {
      setupTsLanguageJob =
          editorScope
              .launch {
                // 包一层 try-catch 防御: 即使 forFile 内部漏掉了某个 Error
                // (如 ExceptionInInitializerError), 也要保证 callback 被调用,
                // 否则 editor 永远不切换 language, 文件全黑字.
                val lang = try {
                  TreeSitterLanguageProvider.forFile(file, context)
                } catch (t: Throwable) {
                  log.error("Failed to create tree sitter language for file: {}", file, t)
                  null
                }
                withContext(Dispatchers.Main) { callback(lang) }
              }
              .also { job ->
                job.invokeOnCompletion { err ->
                  if (err != null && err !is java.util.concurrent.CancellationException) {
                    log.error("Failed to setup tree sitter language for file: {}", file, err)
                  }
                  setupTsLanguageJob = null
                }
              }
      return
    }

    // 3. Fallback / Legacy Language Support
    val lang =
        when (FileUtils.getFileExtension(file)) {
          "gradle" -> GroovyLanguage()
          "c",
          "h",
          "cc",
          "cpp",
          "cxx",
          "hpp" -> CppLanguage()
          else -> EmptyLanguage()
        }

    callback(lang)
  }

  /** Initialize the editor. */
  protected open fun initEditor() {

    lineNumberMarginLeft = SizeUtils.dp2px(2f).toFloat()

    _actionsMenu = EditorActionsMenu(this).also { it.init() }

    markUnmodified()

    searcher = IDEEditorSearcher(this)
    colorScheme = SchemeAndroidIDE.newInstance(context)
    inputType = createInputTypeFlags()
    val backgroundColor = getSystemBackgroundColor()
    setBackgroundColor(backgroundColor)

    val window = EditorCompletionWindow(this)
    window.setAdapter(CompletionListAdapter())
    replaceComponent(EditorAutoCompletion::class.java, window)

    getComponent(EditorTextActionWindow::class.java).isEnabled = false

    // [Performance] Cache render nodes for long lines to avoid lag on huge files
    props.cacheRenderNodeForLongLines = true
    // [Feature] Enable fast deletion of empty lines
    props.deleteEmptyLineFast = true

    registerToEventBusIfNeeded()
  }

  private fun isSystemInDarkMode(): Boolean {
    val nightModeFlags =
        context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
    return nightModeFlags == android.content.res.Configuration.UI_MODE_NIGHT_YES
  }

  private fun getSystemBackgroundColor(): Int {
    val typedValue = android.util.TypedValue()
    val theme = context.theme

    return when {
      // Material 3 background
      theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, typedValue, true) -> {
        typedValue.data
      }
      // Fallback to Material 2 background
      theme.resolveAttribute(
          com.google.android.material.R.attr.backgroundColor,
          typedValue,
          true,
      ) -> {
        typedValue.data
      }
      // Android system background
      theme.resolveAttribute(android.R.attr.colorBackground, typedValue, true) -> {
        typedValue.data
      }
      // Ultimate fallback
      else -> {
        if (isSystemInDarkMode()) 0xFF1E1E1E.toInt() else 0xFFFFFFFF.toInt()
      }
    }
  }

  private fun getHistoryIndex(undoManager: UndoManager): Int {
    if (mUndoManagerField == null) {
      try {
        mUndoManagerField =
            undoManager.javaClass.getDeclaredField("stackPointer").apply { isAccessible = true }
      } catch (e: NoSuchFieldException) {
        log.error("Failed to get 'stackPointer' field from UndoManager", e)
        return -1
      }
    }
    return try {
      mUndoManagerField!!.getInt(undoManager)
    } catch (e: Exception) {
      log.error("Failed to get value of 'stackPointer' from UndoManager", e)
      -1
    }
  }

  override fun setSelectionAround(line: Int, column: Int) {
    editorFeatures.setSelectionAround(line, column)
  }

  /** Helper to jump to a specific line and column, ensuring it's visible and selected. */
  fun jumpToLine(line: Int, column: Int = 0, selectLine: Boolean = false) {
    if (selectLine) {
      // Select whole line
      setSelectionAround(line, column)
    } else {
      // Just cursor placement
      setSelection(line, column)
    }
    ensurePositionVisible(line, column)
  }
}
