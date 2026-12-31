package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.command.EditorCommand
import com.zerostudio.idea.editor.api.command.EditorCommandHandler
import com.zerostudio.idea.editor.api.command.EditorCommandHandlerChain
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransaction
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionListener
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditDeltaTransformer
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorViewportState
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession
import com.zerostudio.idea.editor.api.session.EditorState
import com.zerostudio.idea.editor.api.session.EditorStateListener
import com.zerostudio.idea.editor.api.session.EditorStateSubscription
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Production [EditorSession] synchronized to one authoritative [EditorDocument].
 *
 * Document commits update `documentVersion` and `cursor` atomically inside a single [EditorState]
 * publication via [EditDeltaTransformer]. Listener callbacks always execute outside the session
 * lock in publication order.
 */
class DefaultEditorSession(
  override val document: EditorDocument,
  initialConfiguration: EditorConfiguration = EditorConfiguration(),
  initialCursors: EditorCursorSet = EditorCursorSet.single(TextOffset(0L)),
  extraCommandHandlers: (EditorSession) -> List<EditorCommandHandler> = { emptyList() },
  private val onClosed: (DefaultEditorSession) -> Unit = {},
) : EditorSession {
  private val lock = ReentrantLock()
  private val closed = AtomicBoolean(false)
  private val draining = AtomicBoolean(false)
  private val listeners = CopyOnWriteArrayList<EditorStateListener>()
  private val pendingNotifications = ConcurrentLinkedQueue<EditorState>()
  private val mutableState: MutableStateFlow<EditorState>
  private val committedSubscription: CommittedDocumentTransactionSubscription?
  private val fallbackSubscription: DocumentChangeSubscription?
  private val builtInHandler = DefaultEditorCommandHandlers(this)
  private val commandChain: EditorCommandHandlerChain

  @Volatile
  private var attachedLanguage: LanguageSession? = null

  init {
    val initialVersion = document.version
    val initialLength = document.byteLength
    val clampedCursors = clampCursorsToLength(initialCursors, initialLength)
    mutableState = MutableStateFlow(
      EditorState(
        documentVersion = initialVersion,
        cursor = clampedCursors,
        configuration = initialConfiguration,
      ),
    )

    commandChain = EditorCommandHandlerChain(
      extraCommandHandlers(this) + builtInHandler,
    )

    // Prefer lossless committed-transaction records; gracefully fall back to coarse change
    // notifications for lightweight test documents that do not implement the richer listener.
    val rich = try {
      document.addCommittedTransactionListener(
        CommittedDocumentTransactionListener(::onCommittedTransaction),
      )
    } catch (_: UnsupportedOperationException) {
      null
    }
    committedSubscription = rich
    fallbackSubscription = if (rich == null) {
      document.addChangeListener(DocumentChangeListener { change ->
        onCoarseDocumentChanged(change.newVersion)
      })
    } else {
      null
    }
  }

  override val stateFlow: StateFlow<EditorState> = mutableState.asStateFlow()

  override val state: EditorState
    get() = mutableState.value

  override val language: LanguageSession?
    get() = attachedLanguage

  override fun updateConfiguration(configuration: EditorConfiguration) {
    publishUpdate { current -> current.copy(configuration = configuration) }
  }

  override fun updateCursors(cursors: EditorCursorSet) {
    val length = document.byteLength
    publishUpdate { current ->
      current.copy(cursor = clampCursorsToLength(cursors, length))
    }
  }

  override fun updateViewport(viewport: EditorViewportState) {
    publishUpdate { current -> current.copy(viewport = viewport) }
  }

  /** Publishes IME/focus/selection interaction flags in one atomic state transition. */
  fun updateInteractionState(
    isFocused: Boolean = state.isFocused,
    isComposing: Boolean = state.isComposing,
    isSelecting: Boolean = state.isSelecting,
    isBusy: Boolean = state.isBusy,
  ) {
    publishUpdate { current ->
      current.copy(
        isFocused = isFocused,
        isComposing = isComposing,
        isSelecting = isSelecting,
        isBusy = isBusy,
      )
    }
  }

  override fun addStateListener(listener: EditorStateListener): EditorStateSubscription {
    lock.withLock {
      check(!closed.get()) { "Editor session is closed" }
      listeners.add(listener)
    }
    val disposed = AtomicBoolean(false)
    return object : EditorStateSubscription {
      override fun close() {
        if (disposed.compareAndSet(false, true)) listeners.remove(listener)
      }
    }
  }

  override suspend fun execute(command: EditorCommand): CommandResult {
    check(!closed.get()) { "Editor session is closed" }
    return commandChain.execute(command)
  }

  override suspend fun attachLanguage(language: LanguageSession?) {
    check(!closed.get()) { "Editor session is closed" }
    val previous = lock.withLock {
      val prev = attachedLanguage
      attachedLanguage = language
      prev
    }
    if (previous !== null && previous !== language) {
      runCatching { previous.close() }
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    val languageToClose = lock.withLock {
      attachedLanguage.also { attachedLanguage = null }
    }
    runCatching { committedSubscription?.close() }
    runCatching { fallbackSubscription?.close() }
    runCatching { languageToClose?.close() }
    listeners.clear()
    pendingNotifications.clear()
    onClosed(this)
  }

  private fun onCommittedTransaction(transaction: CommittedDocumentTransaction) {
    if (closed.get() || transaction.documentId != document.id) return
    val newLength = document.byteLength
    publishUpdate { current ->
      if (transaction.newVersion.value <= current.documentVersion.value) return@publishUpdate current
      val nextCursors = if (transaction.isFullReplacement || transaction.edits.isEmpty()) {
        clampCursorsToLength(current.cursor, newLength)
      } else {
        val transformed = try {
          EditDeltaTransformer(transaction.edits).transform(current.cursor)
        } catch (_: IllegalArgumentException) {
          current.cursor
        }
        clampCursorsToLength(transformed, newLength)
      }
      current.copy(
        documentVersion = transaction.newVersion,
        cursor = nextCursors,
      )
    }
  }

  private fun onCoarseDocumentChanged(newVersion: DocumentVersion) {
    if (closed.get()) return
    val newLength = document.byteLength
    publishUpdate { current ->
      if (newVersion.value <= current.documentVersion.value) return@publishUpdate current
      current.copy(
        documentVersion = newVersion,
        cursor = clampCursorsToLength(current.cursor, newLength),
      )
    }
  }

  private fun publishUpdate(transform: (EditorState) -> EditorState) {
    val updated = lock.withLock {
      if (closed.get()) return
      val current = mutableState.value
      val next = transform(current)
      if (next == current) return
      mutableState.value = next
      pendingNotifications.add(next)
      next
    }
    if (updated == mutableState.value) drainNotifications()
  }

  private fun drainNotifications() {
    if (!draining.compareAndSet(false, true)) return
    while (true) {
      val next = pendingNotifications.poll()
      if (next != null) {
        listeners.forEach { listener ->
          try {
            listener.onStateChanged(next)
          } catch (_: Exception) {
            // Observer failures must not break state consistency or skip later listeners.
          }
        }
        continue
      }
      draining.set(false)
      if (pendingNotifications.isEmpty()) return
      if (!draining.compareAndSet(false, true)) return
    }
  }

  private fun clampCursorsToLength(cursors: EditorCursorSet, byteLength: Long): EditorCursorSet =
    cursors.mapOffsets { offset ->
      TextOffset(offset.byteOffset.coerceIn(0L, byteLength))
    }
}