package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.DocumentId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Storage port for one document's opaque folding preference record.
 * Implementations must atomically replace the complete byte array on write.
 */
interface FoldingPersistenceStore {
  suspend fun read(documentId: DocumentId): ByteArray?
  suspend fun write(documentId: DocumentId, encodedRecord: ByteArray)
  suspend fun delete(documentId: DocumentId)
}

enum class FoldingPersistenceLoadStatus { LOADED, MISSING, CORRUPT, FOREIGN_DOCUMENT }

data class FoldingPersistenceLoadResult(
  val state: FoldingState,
  val status: FoldingPersistenceLoadStatus,
)

/**
 * Reconciles durable stable region IDs with versioned provider snapshots.
 *
 * A single mutex serializes small, infrequent preference operations and prevents out-of-order
 * writes within this adapter without retaining an unbounded per-document lock registry.
 */
class FoldingPersistenceAdapter(
  private val store: FoldingPersistenceStore,
  private val codec: FoldingStateCodec = FoldingStateCodec(),
) {
  private val ioMutex = Mutex()

  suspend fun load(snapshot: FoldingSnapshot): FoldingPersistenceLoadResult = ioMutex.withLock {
    val encoded = store.read(snapshot.documentId)
      ?: return@withLock FoldingPersistenceLoadResult(
        FoldingState.initial(snapshot),
        FoldingPersistenceLoadStatus.MISSING,
      )

    val record = try {
      codec.decode(encoded)
    } catch (_: IllegalArgumentException) {
      return@withLock FoldingPersistenceLoadResult(
        FoldingState.initial(snapshot),
        FoldingPersistenceLoadStatus.CORRUPT,
      )
    }

    if (record.documentId != snapshot.documentId) {
      return@withLock FoldingPersistenceLoadResult(
        FoldingState.initial(snapshot),
        FoldingPersistenceLoadStatus.FOREIGN_DOCUMENT,
      )
    }

    val currentIds = snapshot.regions.mapTo(HashSet()) { it.id }
    val full = snapshot.isComplete && snapshot.computedRange == null
    val collapsed = LinkedHashSet<String>()
    if (full) record.collapsedRegionIds.filterTo(collapsed) { it in currentIds }
    else collapsed.addAll(record.collapsedRegionIds)

    snapshot.regions.forEach { region ->
      if (region.collapsedByDefault && region.id !in record.knownRegionIds) {
        collapsed += region.id
      }
    }
    FoldingPersistenceLoadResult(
      FoldingState(snapshot.documentId, snapshot.documentVersion, collapsed),
      FoldingPersistenceLoadStatus.LOADED,
    )
  }

  suspend fun save(snapshot: FoldingSnapshot, state: FoldingState) = ioMutex.withLock {
    require(snapshot.documentId == state.documentId &&
      snapshot.documentVersion == state.documentVersion
    ) { "Folding state must match the snapshot being persisted" }

    val currentIds = snapshot.regions.mapTo(LinkedHashSet()) { it.id }
    val full = snapshot.isComplete && snapshot.computedRange == null
    val knownIds = if (full) {
      currentIds
    } else {
      val previous = store.read(snapshot.documentId)?.let { bytes ->
        runCatching { codec.decode(bytes) }.getOrNull()
      }
      LinkedHashSet<String>().apply {
        previous?.takeIf { it.documentId == snapshot.documentId }?.knownRegionIds?.let(::addAll)
        addAll(currentIds)
      }
    }
    if (!full) knownIds.addAll(state.collapsedRegionIds)
    val collapsedIds = if (full) {
      state.collapsedRegionIds.filterTo(LinkedHashSet()) { it in currentIds }
    } else {
      LinkedHashSet(state.collapsedRegionIds)
    }
    store.write(
      snapshot.documentId,
      codec.encode(FoldingPersistenceRecord(snapshot.documentId, knownIds, collapsedIds)),
    )
  }

  suspend fun clear(documentId: DocumentId) = ioMutex.withLock {
    store.delete(documentId)
  }
}
