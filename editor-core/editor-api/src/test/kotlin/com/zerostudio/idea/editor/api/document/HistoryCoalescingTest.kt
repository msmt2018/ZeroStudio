package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCoalescingTest {
  private val policy = DocumentHistoryPolicy(
    mergeDelayMillis = 500,
    maxMergeEditBytes = 32,
  )

  @Test
  fun mergesCompatibleContinuousTypingWithinTimeAndPayloadBudgets() {
    assertTrue(
      HistoryCoalescing.canMerge(
        descriptor(kind = HistoryMergeKind.TYPING, version = 1, time = 100, bytes = 12),
        descriptor(kind = HistoryMergeKind.TYPING, version = 2, time = 600, bytes = 20),
        policy,
      ),
    )
  }

  @Test
  fun rejectsDiscreteOperationsAndDifferentKindsOrOrigins() {
    val previous = descriptor(kind = HistoryMergeKind.TYPING, version = 1, time = 100)
    assertFalse(
      HistoryCoalescing.canMerge(
        previous,
        descriptor(kind = HistoryMergeKind.DISCRETE, version = 2, time = 110),
        policy,
      ),
    )
    assertFalse(
      HistoryCoalescing.canMerge(
        previous,
        descriptor(kind = HistoryMergeKind.BACKSPACE, version = 2, time = 110),
        policy,
      ),
    )
    assertFalse(
      HistoryCoalescing.canMerge(
        previous.copy(origin = EditOrigin.FORMATTER),
        descriptor(kind = HistoryMergeKind.TYPING, version = 2, time = 110),
        policy,
      ),
    )
  }

  @Test
  fun rejectsCursorDiscontinuityAndTimeOrPayloadBudgetOverflow() {
    val previous = descriptor(kind = HistoryMergeKind.TYPING, version = 1, time = 100, bytes = 20)
    assertFalse(
      HistoryCoalescing.canMerge(
        previous,
        descriptor(kind = HistoryMergeKind.TYPING, version = 2, time = 101, bytes = 1, token = "other"),
        policy,
      ),
    )
    assertFalse(
      HistoryCoalescing.canMerge(
        previous,
        descriptor(kind = HistoryMergeKind.TYPING, version = 2, time = 601, bytes = 1),
        policy,
      ),
    )
    assertFalse(
      HistoryCoalescing.canMerge(
        previous,
        descriptor(kind = HistoryMergeKind.TYPING, version = 2, time = 101, bytes = 13),
        policy,
      ),
    )
  }

  @Test
  fun rejectsOutOfOrderTimestampsAndDirectionSwitches() {
    assertFalse(
      HistoryCoalescing.canMerge(
        descriptor(kind = HistoryMergeKind.BACKSPACE, version = 2, time = 200),
        descriptor(kind = HistoryMergeKind.BACKSPACE, version = 3, time = 199),
        policy,
      ),
    )
    assertFalse(
      HistoryCoalescing.canMerge(
        descriptor(kind = HistoryMergeKind.BACKSPACE, version = 2, time = 200),
        descriptor(kind = HistoryMergeKind.DELETE_FORWARD, version = 3, time = 201),
        policy,
      ),
    )
  }

  private fun descriptor(
    kind: HistoryMergeKind,
    version: Long,
    time: Long,
    bytes: Long = 1,
    token: String = "primary-cursor-state",
    origin: EditOrigin = EditOrigin.USER,
  ) = HistoryMergeDescriptor(
    documentVersion = DocumentVersion(version),
    kind = kind,
    origin = origin,
    cursorContinuity = CursorContinuityToken(token),
    committedAtMillis = time,
    payloadBytes = bytes,
  )
}
