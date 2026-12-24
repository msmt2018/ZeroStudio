package com.zerostudio.idea.treesitter.api

import com.zerostudio.idea.treesitter.TSInputEdit
import com.zerostudio.idea.treesitter.TSNode
import com.zerostudio.idea.treesitter.TSQuery
import com.zerostudio.idea.treesitter.TSQueryCapture
import com.zerostudio.idea.treesitter.TSQueryCursor
import com.zerostudio.idea.treesitter.TSQueryMatch
import com.zerostudio.idea.treesitter.TSTree

/**
 * Compatibility bridge for legacy Sora call sites.
 *
 * The concrete TreeSitter* wrappers remain the owners of pooled objects. These extensions
 * deliberately do not introduce aliases or a second pool; they delegate recycling to the
 * existing wrapper when the runtime value is one of those wrappers.
 */
fun TSInputEdit.recycle() {
  (this as? TreeSitterInputEdit)?.recycle()
}

fun TSNode.recycle() {
  (this as? TreeSitterNode)?.recycle()
}

fun TSQueryCapture.recycle() {
  (this as? TreeSitterQueryCapture)?.recycle()
}

fun TSQueryMatch.recycle() {
  (this as? TreeSitterQueryMatch)?.recycle()
}

val TSQueryCapture.isRecycled: Boolean
  get() = (this as? TreeSitterQueryCapture)?.isRecycled ?: false

/**
 * Executes a query against the current tree root while preserving the legacy callback contract.
 * The cursor, query and tree remain owned by their existing lifecycle owners.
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

  exec(query, tree.rootNode)
  var result: T? = null
  while (matchCondition() && whileTrue()) {
    if (!query.canAccess() || !tree.canAccess() || !canAccess()) {
      onClosedOrEdited()
      break
    }
    val match = nextMatch() ?: break
    val next = block(match)
    if (next != null) result = next
  }
  return result
}
