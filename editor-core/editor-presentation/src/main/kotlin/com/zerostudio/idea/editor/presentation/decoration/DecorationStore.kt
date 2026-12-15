package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

enum class DecorationStoreResult { APPLIED, STALE_VERSION, SCOPE_CONFLICT, BUDGET_EXCEEDED }

/** Thread-safe, revision-fenced owner for provider decoration batches. */
class DecorationStore(
  private val maxSourcesPerDocument: Int = 128,
  private val maxBatchesPerDocument: Int = 4096,
  private val maxDecorationsPerDocument: Int = 100_000,
) {
  private data class ShardKey(val sourceId: String, val start: Long?, val end: Long?)
  private data class Entry(
    val version: DocumentVersion,
    val generation: Long,
    val batches: LinkedHashMap<ShardKey, DecorationBatch>,
  )
  private val documents = LinkedHashMap<DocumentId, Entry>()

  init { require(maxSourcesPerDocument > 0 && maxBatchesPerDocument > 0 && maxDecorationsPerDocument > 0) }

  @Synchronized
  fun replace(batch: DecorationBatch): DecorationStoreResult {
    val existing = documents[batch.documentId]
    if (existing != null && batch.documentVersion.value < existing.version.value) return DecorationStoreResult.STALE_VERSION
    val entry = if (existing == null || batch.documentVersion.value > existing.version.value) {
      Entry(batch.documentVersion, existing?.generation ?: 0L, LinkedHashMap())
    } else existing

    val sourceBatches = entry.batches.values.filter { it.sourceId == batch.sourceId }
    val hasComplete = sourceBatches.any { it.computedRange == null }
    val hasPartial = sourceBatches.any { it.computedRange != null }
    if ((batch.computedRange == null && hasPartial) || (batch.computedRange != null && hasComplete)) {
      return DecorationStoreResult.SCOPE_CONFLICT
    }
    if (batch.computedRange != null && sourceBatches.any { previous ->
        previous.computedRange?.let { overlaps(it, batch.computedRange) } == true &&
          previous.computedRange != batch.computedRange
      }) return DecorationStoreResult.SCOPE_CONFLICT

    val key = batch.computedRange?.let { ShardKey(batch.sourceId, it.start.byteOffset, it.end.byteOffset) }
      ?: ShardKey(batch.sourceId, null, null)
    val replacement = LinkedHashMap(entry.batches)
    if (batch.computedRange == null) replacement.keys.removeAll { it.sourceId == batch.sourceId }
    replacement[key] = batch

    val sourceCount = replacement.values.map(DecorationBatch::sourceId).toSet().size
    val decorationCount = replacement.values.sumOf { it.decorations.size }
    if (sourceCount > maxSourcesPerDocument || replacement.size > maxBatchesPerDocument ||
      decorationCount > maxDecorationsPerDocument) return DecorationStoreResult.BUDGET_EXCEEDED

    documents[batch.documentId] = Entry(batch.documentVersion, entry.generation + 1L, replacement)
    return DecorationStoreResult.APPLIED
  }

  @Synchronized
  fun snapshot(documentId: DocumentId): DocumentDecorationSnapshot? {
    val entry = documents[documentId] ?: return null
    return DocumentDecorationSnapshot(documentId, entry.version, entry.generation, entry.batches.values.toList())
  }

  @Synchronized
  fun removeSource(documentId: DocumentId, sourceId: String): Boolean {
    val entry = documents[documentId] ?: return false
    val replacement = LinkedHashMap(entry.batches)
    val removed = replacement.keys.removeAll { it.sourceId == sourceId }
    if (removed) documents[documentId] = Entry(entry.version, entry.generation + 1L, replacement)
    return removed
  }

  /** Optimistic atomic revision advance; generation fencing prevents lost same-version updates. */
  @Synchronized
  fun advanceDocument(
    documentId: DocumentId,
    expectedVersion: DocumentVersion,
    expectedGeneration: Long,
    targetVersion: DocumentVersion,
    batches: List<DecorationBatch>,
  ): Boolean {
    val entry = documents[documentId] ?: return false
    if (entry.version != expectedVersion || entry.generation != expectedGeneration ||
      targetVersion.value <= expectedVersion.value) return false
    if (batches.any { it.documentId != documentId || it.documentVersion != targetVersion }) return false

    val uniqueKeys = LinkedHashMap<ShardKey, DecorationBatch>()
    val sourceModes = HashMap<String, Boolean>()
    val sourceScopes = HashMap<String, MutableList<com.zerostudio.idea.editor.api.model.TextRange>>()
    for (batch in batches) {
      val partial = batch.computedRange != null
      val previousMode = sourceModes.putIfAbsent(batch.sourceId, partial)
      if (previousMode != null && previousMode != partial) return false
      val scope = batch.computedRange
      if (scope != null) {
        val scopes = sourceScopes.getOrPut(batch.sourceId) { ArrayList() }
        if (scopes.any { overlaps(it, scope) }) return false
        scopes += scope
      }
      val key = scope?.let { ShardKey(batch.sourceId, it.start.byteOffset, it.end.byteOffset) }
        ?: ShardKey(batch.sourceId, null, null)
      if (uniqueKeys.put(key, batch) != null) return false
    }
    if (uniqueKeys.values.map(DecorationBatch::sourceId).toSet().size > maxSourcesPerDocument ||
      uniqueKeys.size > maxBatchesPerDocument ||
      uniqueKeys.values.sumOf { it.decorations.size } > maxDecorationsPerDocument) return false

    documents[documentId] = Entry(targetVersion, entry.generation + 1L, uniqueKeys)
    return true
  }

  @Synchronized fun removeDocument(documentId: DocumentId): Boolean = documents.remove(documentId) != null

  private fun overlaps(
    left: com.zerostudio.idea.editor.api.model.TextRange,
    right: com.zerostudio.idea.editor.api.model.TextRange,
  ): Boolean = left.start.byteOffset < right.end.byteOffset && right.start.byteOffset < left.end.byteOffset
}
