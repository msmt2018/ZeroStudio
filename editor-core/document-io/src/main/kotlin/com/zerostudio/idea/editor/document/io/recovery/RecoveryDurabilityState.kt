package com.zerostudio.idea.editor.document.io.recovery

data class RecoveryDurabilityState(
  val acceptedSequence: Long,
  val durableSequence: Long,
  val queueDepth: Int,
  val degraded: Boolean,
  val lastFailureCategory: String?,
) {
  init {
    require(acceptedSequence >= 0L && durableSequence >= 0L)
    require(durableSequence <= acceptedSequence || acceptedSequence == 0L)
    require(queueDepth >= 0)
    require(lastFailureCategory == null || lastFailureCategory.length <= 128)
  }

  val hasUndurableWork: Boolean get() = acceptedSequence > durableSequence

  companion object {
    val EMPTY = RecoveryDurabilityState(0L, 0L, 0, false, null)
  }
}