/*
 * Copyright © 2026 Github Lzhiyong
 * Algorithmic adaptation by ZeroStudio contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.zerostudio.idea.editor.presentation.rendering

import java.util.Collections

/**
 * Compose-renderer row recording state machine ported from the checked-in RowCache reference.
 * It owns only caller-supplied recording handles, never text, snapshots or layout state.
 * Long, zero-based row identities support multi-million-line documents.
 *
 * CURRENT/STALE_STYLES recordings remain visible until restyling succeeds. Text edits turn
 * styled recordings into STALE_TEXT and mark changed/newly exposed rows urgent. Unchanged rows
 * below an edit move with their recording instead of being re-recorded.
 *
 * Confined to the renderer frame thread; producers must enqueue invalidations through the host.
 */
class EditorRowCache<N>(
  private val capacity: () -> Int,
  private val create: () -> N,
  private val release: (N) -> Unit = {},
) {
  enum class State { NEW, PLAIN, CURRENT, STALE_STYLES, STALE_TEXT }
  enum class Action { NONE, RECORD, RECORD_STYLED, RESTYLE }

  class Entry<N> internal constructor(val node: N, private val owner: Any) {
    var row: Long? = null
      internal set
    var state: State = State.NEW
      internal set
    internal fun belongsTo(candidate: Any): Boolean = owner === candidate
  }

  private val owner = Any()
  private val byRow = HashMap<Long, Entry<N>>()
  private val spare = ArrayList<Entry<N>>()
  private var urgentRange: LongRange? = null

  val isEmpty: Boolean get() = byRow.isEmpty() && spare.isEmpty()
  val size: Int get() = byRow.size + spare.size
  val assignedRowCount: Int get() = byRow.size

  fun nodes(): List<N> = Collections.unmodifiableList(
    ArrayList<N>(size).also { result ->
      byRow.values.forEach { result += it.node }
      spare.forEach { result += it.node }
    },
  )

  fun peek(row: Long): Entry<N>? = byRow[row]

  fun entryFor(row: Long, visibleRows: LongRange): Entry<N> {
    require(row >= 0L) { "Logical row must be non-negative" }
    require(!visibleRows.isEmpty() && visibleRows.first >= 0L) {
      "Visible row range must be non-empty and non-negative"
    }
    require(visibleRows.last - visibleRows.first < MAX_VISIBLE_ROWS) {
      "Visible row range exceeds the renderer row budget"
    }
    require(row in visibleRows) { "Requested recording row must belong to the visible range" }
    byRow[row]?.let { return it }
    val configuredCapacity = capacity()
    require(configuredCapacity > 0) { "Row recording capacity must be positive" }
    trimSpare(configuredCapacity)

    val entry = when {
      spare.isNotEmpty() -> spare.removeAt(spare.lastIndex)
      byRow.size < configuredCapacity -> Entry(create(), owner)
      else -> takeFarthestOffscreen(visibleRows) ?: Entry(create(), owner)
    }
    entry.row = row
    entry.state = State.NEW
    check(byRow.put(row, entry) == null) { "A recording is already assigned to row $row" }
    return entry
  }

  fun actionFor(entry: Entry<N>, hasRecording: Boolean): Action {
    requireOwnedAndAssigned(entry)
    val row = checkNotNull(entry.row)
    if (!hasRecording) return if (isUrgent(row)) Action.RECORD_STYLED else Action.RECORD
    return when (entry.state) {
      State.NEW -> if (isUrgent(row)) Action.RECORD_STYLED else Action.RECORD
      State.STALE_TEXT -> Action.RECORD_STYLED
      State.PLAIN -> if (isUrgent(row)) Action.RECORD_STYLED else Action.RESTYLE
      State.STALE_STYLES -> Action.RESTYLE
      State.CURRENT -> Action.NONE
    }
  }

  fun recorded(entry: Entry<N>, styled: Boolean) {
    requireOwnedAndAssigned(entry)
    val row = checkNotNull(entry.row)
    require(styled || (entry.state == State.NEW && !isUrgent(row))) {
      "A stale or previously recorded row cannot be replaced with an unstyled recording"
    }
    entry.state = if (styled) State.CURRENT else State.PLAIN
  }

  fun invalidateText(firstRow: Long, lastRow: Long) {
    require(firstRow >= 0L && (lastRow < firstRow || lastRow >= 0L))
    if (lastRow < firstRow) return
    byRow.values.forEach { entry ->
      val row = checkNotNull(entry.row)
      if (row in firstRow..lastRow) markTextChanged(entry)
    }
    addUrgent(firstRow, lastRow)
  }

  fun invalidateAllText() {
    byRow.values.forEach(::markTextChanged)
    addUrgent(0L, Long.MAX_VALUE)
  }

  /** Style invalidation never replaces the old recording until a styled replacement is ready. */
  fun invalidateStyles(firstRow: Long, lastRow: Long) {
    require(firstRow >= 0L && (lastRow < firstRow || lastRow >= 0L))
    if (lastRow < firstRow) return
    byRow.values.forEach { entry ->
      val row = checkNotNull(entry.row)
      if (row in firstRow..lastRow && entry.state == State.CURRENT) {
        entry.state = State.STALE_STYLES
      }
    }
  }

  fun invalidateAllStyles() {
    byRow.values.forEach { if (it.state == State.CURRENT) it.state = State.STALE_STYLES }
  }

  /**
   * Reconciles one edit. Empty replaced ranges use an end row smaller than firstRow.
   * Shifted keys are preflighted before mutation, preventing partial re-keying on overflow.
   */
  fun onEdited(firstRow: Long, lastRowBefore: Long, lastRowAfter: Long) {
    require(firstRow >= 0L && lastRowBefore >= -1L && lastRowAfter >= -1L)
    require(lastRowBefore == firstRow - 1L || lastRowBefore >= firstRow) {
      "The replaced row range must be empty or start at firstRow"
    }
    require(lastRowAfter == firstRow - 1L || lastRowAfter >= firstRow) {
      "The replacement row range must be empty or start at firstRow"
    }
    val spareCapacity = capacity()
    require(spareCapacity > 0) { "Row recording capacity must be positive" }
    val delta = Math.subtractExact(lastRowAfter, lastRowBefore)
    val edited = ArrayList<Entry<N>>()
    val below = ArrayList<Pair<Entry<N>, Long>>()
    val released = ArrayList<Entry<N>>()
    val resultingRows = HashSet<Long>(byRow.size)

    // Preflight every resulting row key and every arithmetic operation before changing state.
    byRow.values.forEach { entry ->
      val row = checkNotNull(entry.row)
      when {
        row < firstRow -> check(resultingRows.add(row)) { "Duplicate cached row $row" }
        row <= lastRowBefore && row <= lastRowAfter -> {
          edited += entry
          check(resultingRows.add(row)) { "Edit produced duplicate cached row $row" }
        }
        row <= lastRowBefore -> released += entry
        else -> {
          val shiftedRow = Math.addExact(row, delta)
          check(resultingRows.add(shiftedRow)) { "Edit produced duplicate cached row $shiftedRow" }
          below += entry to shiftedRow
        }
      }
    }

    val shiftedUrgent = urgentRange?.let { range ->
      val first = if (range.first > lastRowBefore) shiftUrgentEndpoint(range.first, delta) else range.first
      val last = if (range.last > lastRowBefore) shiftUrgentEndpoint(range.last, delta) else range.last
      first..last
    }

    // All validation succeeded; the following section applies the edit atomically to cache state.
    edited.forEach(::markTextChanged)
    released.forEach { entry ->
      byRow.remove(checkNotNull(entry.row))
      entry.row = null
      entry.state = State.NEW
      if (spare.size < spareCapacity) spare += entry else release(entry.node)
    }
    if (delta != 0L) {
      below.forEach { (entry, _) -> byRow.remove(checkNotNull(entry.row)) }
      below.forEach { (entry, shiftedRow) ->
        entry.row = shiftedRow
        check(byRow.put(shiftedRow, entry) == null) { "Edit produced duplicate cached row $shiftedRow" }
      }
    }
    urgentRange = shiftedUrgent
    addUrgent(firstRow, if (delta == 0L) lastRowAfter else Long.MAX_VALUE)
  }

  fun endFrame() { urgentRange = null }

  fun clear(): List<N> {
    val released = nodes()
    byRow.clear()
    spare.clear()
    urgentRange = null
    return released
  }

  private fun trimSpare(maximum: Int) {
    while (spare.size > maximum) {
      val excess = spare.removeAt(spare.lastIndex)
      release(excess.node)
    }
  }

  private fun takeFarthestOffscreen(visibleRows: LongRange): Entry<N>? {
    var farthest: Entry<N>? = null
    var greatestDistance = -1L
    byRow.values.forEach { entry ->
      val row = checkNotNull(entry.row)
      val distance = when {
        row < visibleRows.first -> visibleRows.first - row
        row > visibleRows.last -> row - visibleRows.last
        else -> return@forEach
      }
      if (distance > greatestDistance) {
        greatestDistance = distance
        farthest = entry
      }
    }
    return farthest?.also { byRow.remove(checkNotNull(it.row)) }
  }

  private fun markTextChanged(entry: Entry<N>) {
    entry.state = when (entry.state) {
      State.CURRENT, State.STALE_STYLES, State.STALE_TEXT -> State.STALE_TEXT
      State.NEW, State.PLAIN -> State.NEW
    }
  }

  private fun shiftUrgentEndpoint(row: Long, delta: Long): Long =
    if (row == Long.MAX_VALUE) Long.MAX_VALUE else Math.addExact(row, delta)

  private fun addUrgent(first: Long, last: Long) {
    if (last < first) return
    val old = urgentRange
    urgentRange = if (old == null) first..last
    else minOf(old.first, first)..maxOf(old.last, last)
  }

  private fun isUrgent(row: Long): Boolean = urgentRange?.contains(row) == true

  private fun requireOwnedAndAssigned(entry: Entry<N>) {
    require(entry.belongsTo(owner)) { "Row cache entry belongs to another cache" }
    val row = entry.row ?: error("Row cache entry is not assigned")
    require(byRow[row] === entry) { "Row cache entry is no longer assigned" }
  }

  companion object {
    const val MAX_VISIBLE_ROWS: Long = 8_192L
  }
}
