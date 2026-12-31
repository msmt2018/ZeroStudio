package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.command.EditorCommandHandler
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.engine.EditorEngine
import com.zerostudio.idea.editor.api.engine.EngineCapabilities
import com.zerostudio.idea.editor.api.engine.EngineCapabilitySnapshot
import com.zerostudio.idea.editor.api.engine.EngineFeature
import com.zerostudio.idea.editor.api.engine.EngineFeatureAvailability
import com.zerostudio.idea.editor.api.engine.EngineFeatureStatus
import com.zerostudio.idea.editor.api.engine.toSnapshot
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Default engine creating version-consistent [DefaultEditorSession] instances over any
 * authoritative [EditorDocument]. Capabilities reflect only implemented runtime features.
 */
class DefaultEditorEngine(
  private val engineId: String = "zerostudio-native-editor",
  private val extraCommandHandlers: (EditorSession) -> List<EditorCommandHandler> = { emptyList() },
) : EditorEngine {
  private val closed = AtomicBoolean(false)
  private val lock = Any()
  private val activeSessions = LinkedHashSet<DefaultEditorSession>()

  override val capabilities: EngineCapabilities = EngineCapabilities(
    supported = setOf(
      EngineFeature.DOCUMENT_TRANSACTIONS,
      EngineFeature.UNDO_REDO,
      EngineFeature.MULTI_CURSOR,
      EngineFeature.MULTI_SELECTION,
      EngineFeature.IME_COMPOSING,
      EngineFeature.HARDWARE_KEYBOARD,
      EngineFeature.AUTO_INDENT,
      EngineFeature.LINE_ENDING_PRESERVATION,
    ),
    experimental = setOf(
      EngineFeature.LARGE_FILE_PAGING,
    ),
    unsupported = setOf(
      EngineFeature.RECTANGULAR_SELECTION,
      EngineFeature.MINIMAP,
    ),
  )

  override val capabilitySnapshot: EngineCapabilitySnapshot = capabilities.toSnapshot(
    engineId = engineId,
    details = mapOf(
      EngineFeature.DOCUMENT_TRANSACTIONS to EngineFeatureAvailability(
        EngineFeature.DOCUMENT_TRANSACTIONS,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.UNDO_REDO to EngineFeatureAvailability(
        EngineFeature.UNDO_REDO,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.MULTI_CURSOR to EngineFeatureAvailability(
        EngineFeature.MULTI_CURSOR,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.MULTI_SELECTION to EngineFeatureAvailability(
        EngineFeature.MULTI_SELECTION,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.IME_COMPOSING to EngineFeatureAvailability(
        EngineFeature.IME_COMPOSING,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.HARDWARE_KEYBOARD to EngineFeatureAvailability(
        EngineFeature.HARDWARE_KEYBOARD,
        EngineFeatureStatus.SUPPORTED,
        providerId = engineId,
      ),
      EngineFeature.LARGE_FILE_PAGING to EngineFeatureAvailability(
        EngineFeature.LARGE_FILE_PAGING,
        EngineFeatureStatus.EXPERIMENTAL,
        providerId = "document-paging",
        reason = "Viewport paging is implemented independently; end-to-end 100 MiB Compose rendering acceptance is pending",
      ),
      EngineFeature.RECTANGULAR_SELECTION to EngineFeatureAvailability(
        EngineFeature.RECTANGULAR_SELECTION,
        EngineFeatureStatus.UNSUPPORTED,
        reason = "Rectangular selection is not yet implemented by the native runtime",
      ),
      EngineFeature.MINIMAP to EngineFeatureAvailability(
        EngineFeature.MINIMAP,
        EngineFeatureStatus.UNSUPPORTED,
        reason = "Minimap presentation is not yet attached to the native editor host",
      ),
    ),
  )

  fun sessions(): List<EditorSession> = synchronized(lock) {
    Collections.unmodifiableList(activeSessions.toList())
  }

  override fun createSession(
    document: EditorDocument,
    configuration: EditorConfiguration,
  ): EditorSession {
    synchronized(lock) {
      check(!closed.get()) { "Editor engine '$engineId' is closed" }
      val session = DefaultEditorSession(
        document = document,
        initialConfiguration = configuration,
        extraCommandHandlers = extraCommandHandlers,
        onClosed = { closing ->
          synchronized(lock) { activeSessions.remove(closing) }
        },
      )
      activeSessions += session
      return session
    }
  }

  override fun close() {
    val toClose = synchronized(lock) {
      if (!closed.compareAndSet(false, true)) return
      activeSessions.toList().also { activeSessions.clear() }
    }
    var failure: Throwable? = null
    toClose.forEach { session ->
      try {
        session.close()
      } catch (closeFailure: Throwable) {
        if (failure == null) failure = closeFailure
        else if (failure !== closeFailure) failure!!.addSuppressed(closeFailure)
      }
    }
    failure?.let { throw it }
  }
}