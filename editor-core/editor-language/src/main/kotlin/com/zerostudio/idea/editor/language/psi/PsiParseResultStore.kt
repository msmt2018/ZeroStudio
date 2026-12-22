package com.zerostudio.idea.editor.language.psi

import java.util.LinkedHashMap

/**
 * Bounded per-document parse-result cache. It retains AST metadata and caller-provided bounded
 * source windows only; it never materializes a complete document or accepts older versions.
 */
class PsiParseResultStore(
  private val maxDocuments: Int = 32,
) : AutoCloseable {
  init { require(maxDocuments > 0) }

  private val entries = LinkedHashMap<String, VersionedPsiParseCoordinator.ParseResult>(
    16,
    0.75f,
    true,
  )
  private var closed = false

  @Synchronized
  fun get(documentId: String, documentVersion: Long): VersionedPsiParseCoordinator.ParseResult? {
    checkOpen()
    require(documentId.isNotBlank())
    require(documentVersion >= 0L)
    return entries[documentId]?.takeIf { it.documentVersion == documentVersion }
  }

  @Synchronized
  fun put(result: VersionedPsiParseCoordinator.ParseResult): Boolean {
    checkOpen()
    val previous = entries[result.documentId]
    if (previous != null && result.documentVersion < previous.documentVersion) return false
    entries[result.documentId] = result
    evictOverflow()
    return true
  }

  @Synchronized
  fun invalidate(documentId: String, minimumVersion: Long? = null): Boolean {
    checkOpen()
    require(documentId.isNotBlank())
    val existing = entries[documentId] ?: return false
    if (minimumVersion != null && existing.documentVersion >= minimumVersion) return false
    entries.remove(documentId)
    return true
  }

  @Synchronized
  fun clear() {
    checkOpen()
    entries.clear()
  }

  @Synchronized
  fun size(): Int {
    checkOpen()
    return entries.size
  }

  private fun evictOverflow() {
    while (entries.size > maxDocuments) {
      val eldest = entries.entries.iterator()
      if (!eldest.hasNext()) return
      eldest.next()
      eldest.remove()
    }
  }

  private fun checkOpen() {
    check(!closed) { "PSI parse result store is closed" }
  }

  @Synchronized
  override fun close() {
    if (closed) return
    entries.clear()
    closed = true
  }
}
