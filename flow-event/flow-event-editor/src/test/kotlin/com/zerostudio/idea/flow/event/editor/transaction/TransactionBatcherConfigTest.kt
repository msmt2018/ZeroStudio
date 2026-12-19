package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import org.junit.Assert.assertEquals
import org.junit.Test

class TransactionBatcherConfigTest {
  @Test
  fun acceptsCombinedStructuralBudgetAcrossDescriptorAndRangeCeilings() {
    val maximumCombinedBudget =
      EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_BATCH +
        EditorPayloadLimits.MAX_CHANGED_RANGES_PER_BATCH

    val config = TransactionBatcherConfig(maxStructuralItems = maximumCombinedBudget)

    assertEquals(maximumCombinedBudget, config.maxStructuralItems)
  }
}
