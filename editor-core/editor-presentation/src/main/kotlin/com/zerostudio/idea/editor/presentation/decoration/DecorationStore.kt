package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

enum class DecorationStoreResult { APPLIED, STALE_VERSION, SCOPE_CONFLICT, BUDGET_EXCEEDED }

/**
 * Thread-safe, revision-fenced owner for provider decoration batches.
 *
 * Complete batches replace all prior batches from that source. Partial batches are independent
 * range shards; a source cannot mix complete and partial batches at one revision because doing so
 * would make completeness and stale-range removal ambiguous.
 */
class DecorationStore(
  private val maxSourcesPerDocument: Int = 128,
  private val maxBatchesPerDocument: Int = 4096,
  private val maxDecorationsPerDocument: Int = 100_000,
) {
  private data class ShardKey(val sourceId: String, val start: Long?, val end: Long?)
  private data class Entry(
    val version: DocumentVersion,
    val batches: LinkedHashMap<ShardKey, DecorationBatch>,
  )

  private val documents = LinkedHashMap<DocumentId, Entry>()

  init {
    require(maxSourcesPerDocument > 0 && maxBatchesPerDocument > 0 && maxDecorationsPerDocument > 0)
  }

  @Synchronized
  fun replace(batch: DecorationBatch): DecorationStoreResult {
    var entry = documents[batch.documentId]
    if (entry != null && batch.documentVersion.value < entry.version.value) {
      return DecorationStoreResult.STALE_VERSION
    }
    if (entry == null || batch.documentVersion.value > entry.version.value) {
      entry = Entry(batch.documentVersion, LinkedHashMap())
      documents[batch.documentId] = entry
    }

    val sourceBatches = entry.batches.values.filter { it.sourceId == batch.sourceId }
    val hasComplete = sourceBatches.any { it.computedRange == null }
    val hasPartial = sourceBatches.any { it.computedRange != null }
    if ((batch.computedRange == null && hasPartial) || (batch.computedRange != null && hasComplete)) {
      return DecorationStoreResult.SCOPE_CONFLICT
    }

    val key = batch.computedRange?.let {
      ShardKey(batch.sourceId, it.start.byteOffset, it.end.byteOffset)
    } ?: ShardKey(batch.sourceId, null, null)
    val replacement = LinkedHashMap(entry.batches)
    if (batch.computedRange == null) {
      replacement.keys.removeAll { it.sourceId == batch.sourceId }
    }
    replacement[key] = batch

    val sourceCount = replacement.values.map(DecorationBatch::sourceId).toSet().size
    val decorationCount = replacement.values.sumOf { it.decorations.size }
    if (sourceCount > maxSourcesPerDocument || replacement.size > maxBatchesPerDocument ||
      decorationCount > maxDecorationsPerDocument
    ) return DecorationStoreResult.BUDGET_EXCEEDED

    documents[batch.documentId] = Entry(entry.version, replacement)
    return DecorationStoreResult.APPLIED
  }

  @Synchronized
  fun snapshot(documentId: DocumentId): DocumentDecorationSnapshot? {
    val entry = documents[documentId] ?: return null
    return DocumentDecorationSnapshot(documentId, entry.version, entry.batches.values.toList())
  }

  @Synchronized
  fun removeSource(documentId: DocumentId, sourceId: String): Boolean {
    val entry = documents[documentId] ?: return false
    val replacement = LinkedHashMap(entry.batches)
    val removed = replacement.keys.removeAll { it.sourceId == sourceId }
    if (removed) documents[documentId] = Entry(entry.version, replacement)
    return removed
  }

  /** Optimistic atomic revision advance; callers must transform every retained source batch first. */
  @Synchronized
  fun advanceDocument(
    documentId: DocumentId,
    expectedVersion: DocumentVersion,
    targetVersion: DocumentVersion,
    batches: List<DecorationBatch>,
  ): Boolean {
    val entry = documents[documentId] ?: return false
    if (entry.version != expectedVersion || targetVersion.value <= expectedVersion.value) return false
    if (batches.any { it.documentId != documentId || it.documentVersion != targetVersion }) return false
    val uniqueKeys = LinkedHashMap<ShardKey, DecorationBatch>()
    for (batch in batches) {
      val key = batch.computedRange?.let {
        ShardKey(batch.sourceId, it.start.byteOffset, it.end.byteOffset)
      } ?: ShardKey(batch.sourceId, null, null)
      if (uniqueKeys.put(key, batch) != null) return false
    }
    if (uniqueKeys.values.map(DecorationBatch::sourceId).toSet().size > maxSourcesPerDocument ||
      uniqueKeys.size > maxBatchesPerDocument ||
      uniqueKeys.values.sumOf { it.decorations.size } > maxDecorationsPerDocument
    ) return false
    documents[documentId] = Entry(targetVersion, uniqueKeys)
    return true
  }

  @Synchronized
  fun removeDocument(documentId: DocumentId): Boolean = documents.remove(documentId) != null
}
