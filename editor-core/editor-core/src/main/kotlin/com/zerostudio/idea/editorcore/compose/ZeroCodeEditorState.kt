package com.zerostudio.idea.editorcore.compose

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.features.SearchMatch
import com.zerostudio.idea.editor.api.features.SearchQuery
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.tools.search.PieceTreeSearchProvider
import com.zerostudio.idea.editorcore.actions.EditorSelectionAnchorState
import com.zerostudio.idea.editorcore.runtime.DefaultEditorEngine
import com.zerostudio.idea.editorcore.runtime.DefaultEditorInputHandler
import com.zerostudio.idea.editorcore.runtime.DefaultEditorSession
import java.io.Closeable

/**
 * Lifecycle-aware state holder for [ZeroCodeEditor].
 *
 * Connects one authoritative [EditorDocument] (e.g. `PieceTreeEditorDocument`) to
 * [DefaultEditorSession], [DefaultEditorInputHandler] and [PieceTreeSearchProvider].
 * Owns only the session/engine resources it creates; the caller owns and closes [document].
 */
@Stable
class ZeroCodeEditorState(
  val document: EditorDocument,
  initialConfiguration: EditorConfiguration = EditorConfiguration(),
  val selectionAnchorState: EditorSelectionAnchorState = EditorSelectionAnchorState(),
  private val engine: DefaultEditorEngine = DefaultEditorEngine(),
) : Closeable {
  val session: DefaultEditorSession = engine.createSession(document, initialConfiguration) as DefaultEditorSession
  val inputHandler: DefaultEditorInputHandler = DefaultEditorInputHandler(session)
  val searchProvider: PieceTreeSearchProvider = PieceTreeSearchProvider(document)

  var verticalScrollPx by mutableFloatStateOf(0f)
    internal set
  var horizontalScrollPx by mutableFloatStateOf(0f)
    internal set
  var searchMatches by mutableStateOf<List<SearchMatch>>(emptyList())
    private set
  var currentSearchIndex by mutableIntStateOf(-1)
    private set
  var activeSearchQuery by mutableStateOf<SearchQuery?>(null)
    private set

  private var closed = false

  val configuration: EditorConfiguration
    get() = session.state.configuration

  fun updateConfiguration(configuration: EditorConfiguration) {
    session.updateConfiguration(configuration)
  }

  suspend fun execute(command: EditorCommand): CommandResult = session.execute(command)

  suspend fun insertText(text: String): CommandResult =
    session.execute(EditorCommand.InsertText(text))

  suspend fun deleteBackward(): CommandResult =
    session.execute(EditorCommand.DeleteBackward)

  suspend fun undo(): CommandResult = session.execute(EditorCommand.Undo)

  suspend fun redo(): CommandResult = session.execute(EditorCommand.Redo)

  suspend fun selectAll(): CommandResult = session.execute(EditorCommand.SelectAll)

  suspend fun search(query: SearchQuery, limit: Int = 2_000): List<SearchMatch> {
    activeSearchQuery = query
    val matches = searchProvider.findAll(query, limit)
    searchMatches = matches
    currentSearchIndex = if (matches.isEmpty()) -1 else 0
    return matches
  }

  suspend fun jumpToNextSearchMatch(): SearchMatch? {
    val matches = searchMatches
    if (matches.isEmpty()) return null
    val nextIndex = (currentSearchIndex + 1) % matches.size
    currentSearchIndex = nextIndex
    val match = matches[nextIndex]
    session.execute(
      com.zerostudio.idea.editor.api.command.AdvancedEditorCommand.SelectRange(match.range),
    )
    return match
  }

  fun clearSearch() {
    activeSearchQuery = null
    searchMatches = emptyList()
    currentSearchIndex = -1
  }

  fun scrollBy(dxPx: Float, dyPx: Float, maxVerticalPx: Float, maxHorizontalPx: Float) {
    if (dxPx.isFinite()) {
      horizontalScrollPx = (horizontalScrollPx + dxPx).coerceIn(0f, maxOf(0f, maxHorizontalPx))
    }
    if (dyPx.isFinite()) {
      verticalScrollPx = (verticalScrollPx + dyPx).coerceIn(0f, maxOf(0f, maxVerticalPx))
    }
  }

  fun searchDecorationsFor(version: DocumentVersion): List<EditorDecoration> =
    searchMatches.mapIndexedNotNull { index, match ->
      if (match.documentVersion != version) {
        null
      } else {
        EditorDecoration(
          id = "search-$index",
          kind = if (index == currentSearchIndex) {
            DecorationKind.CURRENT_SEARCH_MATCH
          } else {
            DecorationKind.SEARCH_MATCH
          },
          range = match.range,
          documentVersion = version,
          priority = if (index == currentSearchIndex) 120 else 80,
        )
      }
    }

  override fun close() {
    if (closed) return
    closed = true
    selectionAnchorState.clear()
    engine.close()
  }
}