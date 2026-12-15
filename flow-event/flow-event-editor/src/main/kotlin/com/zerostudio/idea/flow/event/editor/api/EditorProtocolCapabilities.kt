package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.editor.journal.DocumentChangeJournal
import com.zerostudio.idea.flow.event.editor.journal.JournalDurability
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamConfig
import java.util.Collections

public enum class EditorEventReliability {
  EPHEMERAL,
  STATE,
  ORDERED,
  REPLAYABLE,
  DURABLE,
}

/** Runtime capability declaration derived from the actual stream and journal configuration. */
public class EditorProtocolCapabilities(
  reliabilityLevels: Set<EditorEventReliability>,
  public val maxInlineTransactionBytes: Long,
  public val maxInlineBatchBytes: Long,
  public val maxBatchStructuralItems: Int,
  public val maxBufferedStructuralItems: Int,
  public val maxBufferedInlinePayloadBytes: Long,
  public val maxBufferedBatches: Int,
  public val supportsSnapshotRecovery: Boolean,
  public val journalDurability: JournalDurability?,
) {
  public val reliabilityLevels: Set<EditorEventReliability> =
    Collections.unmodifiableSet(LinkedHashSet(reliabilityLevels))
  public val supportsJournalReplay: Boolean
    get() = journalDurability != null

  public val supportsDurableJournal: Boolean
    get() = journalDurability == JournalDurability.DURABLE

  init {
    require(reliabilityLevels.contains(EditorEventReliability.ORDERED))
    require(maxInlineTransactionBytes in 1L..EditorPayloadLimits.MAX_INLINE_CHANGE_BYTES)
    require(maxInlineBatchBytes in 1L..EditorPayloadLimits.MAX_INLINE_BATCH_BYTES)
    require(maxBufferedInlinePayloadBytes >= maxInlineBatchBytes)
    require(maxBatchStructuralItems > 0 && maxBufferedStructuralItems > 0)
    require(maxBufferedStructuralItems >= maxBatchStructuralItems)
    require(maxBufferedBatches > 0)
    require(Math.multiplyExact(maxBufferedBatches.toLong(), maxInlineBatchBytes) <= maxBufferedInlinePayloadBytes)
    require(Math.multiplyExact(maxBufferedBatches, maxBatchStructuralItems) <= maxBufferedStructuralItems)
    require(!supportsDurableJournal || reliabilityLevels.contains(EditorEventReliability.DURABLE))
    require(supportsJournalReplay == reliabilityLevels.contains(EditorEventReliability.REPLAYABLE))
  }

  public companion object {
    public fun from(
      streamConfig: DocumentStreamConfig,
      journal: DocumentChangeJournal?,
      supportsSnapshotRecovery: Boolean = true,
    ): EditorProtocolCapabilities {
      val durability = journal?.durability
      val levels = linkedSetOf(
        EditorEventReliability.EPHEMERAL,
        EditorEventReliability.STATE,
        EditorEventReliability.ORDERED,
      )
      if (journal != null) levels += EditorEventReliability.REPLAYABLE
      if (durability == JournalDurability.DURABLE) levels += EditorEventReliability.DURABLE
      return EditorProtocolCapabilities(
        reliabilityLevels = levels,
        maxInlineTransactionBytes = minOf(
          EditorPayloadLimits.MAX_INLINE_CHANGE_BYTES,
          streamConfig.maxInlineBatchBytes,
        ),
        maxInlineBatchBytes = streamConfig.maxInlineBatchBytes,
        maxBufferedInlinePayloadBytes = streamConfig.maxBufferedInlinePayloadBytes,
        maxBatchStructuralItems = streamConfig.maxBatchStructuralItems,
        maxBufferedStructuralItems = streamConfig.maxBufferedStructuralItems,
        maxBufferedBatches = streamConfig.bufferCapacity,
        supportsSnapshotRecovery = supportsSnapshotRecovery,
        journalDurability = durability,
      )
    }
  }
}
