package com.zerostudio.idea.treesitter.api

import com.zerostudio.idea.treesitter.TSInputEdit
import com.zerostudio.idea.treesitter.TSNode
import com.zerostudio.idea.treesitter.TSQuery
import com.zerostudio.idea.treesitter.TSQueryCapture
import com.zerostudio.idea.treesitter.TSQueryCursor
import com.zerostudio.idea.treesitter.TSQueryMatch
import com.zerostudio.idea.treesitter.TSTree

/**
 * Source-compatibility names retained for the legacy Sora editor integration.
 *
 * The current Tree-sitter binding returns ordinary Java value wrappers rather than pooled
 * recyclable wrappers. These aliases preserve the old call-site types without introducing a
 * second object pool or attempting to release native resources owned by the Tree-sitter tree.
 */
typealias TreeSitterInputEdit = TSInputEdit
typealias TreeSitterNode = TSNode
typealias TreeSitterQueryCapture = TSQueryCapture
typealias TreeSitterQueryMatch = TSQueryMatch

/**
 * Compatibility no-op: [TSInputEdit] is a plain value wrapper and owns no native allocation.
 */
fun TSInputEdit.recycle() = Unit

/**
 * Compatibility no-op: [TSNode] is a lightweight view over a node owned by its [TSTree].
 * Its lifetime is governed by the tree; callers must close the tree, not recycle the node.
 */
fun TSNode.recycle() = Unit

/**
 * Compatibility no-op: query captures are value wrappers and do not own native allocations.
 */
fun TSQueryCapture.recycle() = Unit

/**
 * Compatibility no-op: query matches are value wrappers and do not own native allocations.
 */
fun TSQueryMatch.recycle() = Unit

/** Legacy pool-state query. Current binding wrappers are never returned to an object pool. */
val TSQueryCapture.isRecycled: Boolean
  get() = false

/**
 * Executes [query] against [tree] and visits each returned match while the cursor remains valid.
 *
 * The legacy implementation recycled pooled wrappers after each callback. The current binding
 * exposes ordinary wrappers, so [recycleNodeAfterUse] is retained as a source-compatible option
 * but requires no action. Native tree/query/cursor ownership remains with their existing owners.
 */
fun <T> TSQueryCursor.safeExecQueryCursor(
  query: TSQuery,
  tree: TSTree,
  recycleNodeAfterUse: Boolean = false,
  matchCondition: () -> Boolean = { true },
  whileTrue: () -> Boolean = { true },
  onClosedOrEdited: () -> Unit = {},
  debugLogging: Boolean = false,
  debugName: String = "TreeSitterQueryCursor.safeExecQueryCursor",
  block: (TSQueryMatch) -> T?,
): T? {
  if (!query.canAccess() || !tree.canAccess()) {
    onClosedOrEdited()
    return null
  }

  return try {
    exec(query, tree.rootNode)
    var result: T? = null
    while (matchCondition() && whileTrue()) {
      val match = nextMatch() ?: break
      val next = block(match)
      if (next != null) result = next
      if (!query.canAccess() || !tree.canAccess()) {
        onClosedOrEdited()
        break
      }
    }
    result
  } catch (failure: RuntimeException) {
    if (!query.canAccess() || !tree.canAccess()) {
      onClosedOrEdited()
    }
    throw failure
  }
}
