package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.ArrayDeque
import java.util.LinkedHashSet

/** Immutable result of one accepted folding command or provider snapshot installation. */
data class FoldingCommandSnapshot(
  val foldingSnapshot: FoldingSnapshot,
  val state: FoldingState,
  val generation: Long,
) {
  init {
    require(foldingSnapshot.documentId == state.documentId)
    require(foldingSnapshot.documentVersion == state.documentVersion)
    require(generation >= 0L)
  }

  val documentId: DocumentId get() = state.documentId
  val documentVersion: DocumentVersion get() = state.documentVersion
}

/**
 * Thread-safe command owner for one active folding snapshot.
 *
 * It owns collapse choices only. Provider jobs, persistence, document transactions, viewport
 * scheduling and rendering remain with their dedicated owners.
 */
class FoldingCommandController(
  private val stateReconciler: FoldingStateReconciler = FoldingStateReconciler(),
  private val regionTreeFactory: (FoldingSnapshot) -> FoldingRegionTree = { FoldingRegionTree.build(it) },
) {
  private val lock = Any()
  private var current: FoldingCommandSnapshot? = null

  fun current(): FoldingCommandSnapshot? = synchronized(lock) { current }

  fun install(snapshot: FoldingSnapshot): FoldingCommandSnapshot = synchronized(lock) {
    val previous = current
    val nextState = if (previous == null) FoldingState.initial(snapshot)
    else stateReconciler.reconcile(previous.foldingSnapshot, previous.state, snapshot)
    val changed = previous == null ||
      previous.foldingSnapshot !== snapshot ||
      previous.state != nextState
    val generation = if (changed) Math.addExact(previous?.generation ?: 0L, 1L)
    else previous!!.generation
    FoldingCommandSnapshot(snapshot, nextState, generation).also { current = it }
  }

  fun fold(regionId: String): FoldingCommandSnapshot = mutate { snapshot, state ->
    state.setCollapsed(snapshot, regionId, true)
  }

  fun unfold(regionId: String): FoldingCommandSnapshot = mutate { snapshot, state ->
    state.setCollapsed(snapshot, regionId, false)
  }

  fun toggle(regionId: String): FoldingCommandSnapshot = mutate { snapshot, state ->
    state.setCollapsed(snapshot, regionId, !state.isCollapsed(regionId))
  }

  fun foldRecursively(regionId: String): FoldingCommandSnapshot = mutate { snapshot, state ->
    val root = requireNotNull(regionTreeFactory(snapshot).node(regionId)) {
      "Unknown fold region '" + regionId + "'"
    }
    val ids = LinkedHashSet(state.collapsedRegionIds)
    val pending = ArrayDeque<FoldingRegionNode>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
      val node = pending.removeLast()
      ids += node.region.id
      node.children.forEach(pending::addLast)
    }
    FoldingState(snapshot.documentId, snapshot.documentVersion, ids)
  }

  fun unfoldRecursively(regionId: String): FoldingCommandSnapshot = mutate { snapshot, state ->
    val root = requireNotNull(regionTreeFactory(snapshot).node(regionId)) {
      "Unknown fold region '" + regionId + "'"
    }
    val ids = LinkedHashSet(state.collapsedRegionIds)
    val pending = ArrayDeque<FoldingRegionNode>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
      val node = pending.removeLast()
      ids.remove(node.region.id)
      node.children.forEach(pending::addLast)
    }
    FoldingState(snapshot.documentId, snapshot.documentVersion, ids)
  }

  fun foldAll(): FoldingCommandSnapshot = mutate { snapshot, state ->
    FoldingState(
      snapshot.documentId,
      snapshot.documentVersion,
      LinkedHashSet(state.collapsedRegionIds).apply {
        addAll(snapshot.regions.map { it.id })
      },
    )
  }

  fun unfoldAll(): FoldingCommandSnapshot = mutate { snapshot, _ ->
    FoldingState(snapshot.documentId, snapshot.documentVersion)
  }

  /** Expands every collapsed ancestor that hides [offset]; a fold's start byte remains visible. */
  fun reveal(offset: Long): FoldingCommandSnapshot {
    require(offset >= 0L)
    return mutate { snapshot, state ->
      val ids = LinkedHashSet(state.collapsedRegionIds)
      regionTreeFactory(snapshot).containingPath(offset).forEach { node ->
        val range = node.region.range
        if (offset > range.start.byteOffset && offset < range.end.byteOffset) {
          ids.remove(node.region.id)
        }
      }
      FoldingState(snapshot.documentId, snapshot.documentVersion, ids)
    }
  }

  private inline fun mutate(
    crossinline transform: (FoldingSnapshot, FoldingState) -> FoldingState,
  ): FoldingCommandSnapshot = synchronized(lock) {
    val previous = requireNotNull(current) {
      "Install a folding provider snapshot before executing folding commands"
    }
    val nextState = transform(previous.foldingSnapshot, previous.state)
    if (nextState == previous.state) return@synchronized previous
    FoldingCommandSnapshot(
      previous.foldingSnapshot,
      nextState,
      Math.addExact(previous.generation, 1L),
    ).also { current = it }
  }
}
