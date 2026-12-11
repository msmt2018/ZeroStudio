package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import java.util.concurrent.ConcurrentHashMap

/** Owns active language-server sessions and routes documents by declared language id. */
class LspSessionRegistry : AutoCloseable {
  private val sessions = ConcurrentHashMap<LspServerId, RegisteredSession>()
  @Volatile private var closed = false

  data class RegisteredSession(
    val languageIds: Set<String>,
    val session: LspSession,
  )

  fun register(languageIds: Set<String>, session: LspSession) {
    check(!closed) { "LSP session registry is closed" }
    require(languageIds.isNotEmpty()) { "At least one language id must be registered" }
    val previous = sessions.putIfAbsent(session.id, RegisteredSession(languageIds, session))
    require(previous == null) { "An LSP session with id ${session.id.value} is already registered" }
    if (closed) {
      sessions.remove(session.id)?.session?.close()
    }
  }

  fun find(id: LspServerId): LspSession? = sessions[id]?.session

  fun sessionsForLanguage(languageId: String): List<LspSession> =
    sessions.values
      .filter { languageId in it.languageIds }
      .map { it.session }

  fun unregister(id: LspServerId, close: Boolean = true): LspSession? {
    val removed = sessions.remove(id)?.session ?: return null
    if (close) removed.close()
    return removed
  }

  override fun close() {
    closed = true
    sessions.values.forEach { runCatching { it.session.close() } }
    sessions.clear()
  }
}
