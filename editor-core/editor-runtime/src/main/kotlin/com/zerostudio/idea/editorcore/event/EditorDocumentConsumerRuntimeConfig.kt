package com.zerostudio.idea.editorcore.event

/** Bounded replay and recovery limits for one document consumer runtime. */
public data class EditorDocumentConsumerRuntimeConfig(
  public val journalReplayPageEntries: Int = 512,
  public val journalReplayPageBytes: Long = 2L * 1024L * 1024L,
  public val journalReplayMaxPagesPerRound: Int = 8,
  public val journalReplayMaxRounds: Int = 4,
  public val snapshotRetryCount: Int = 2,
  public val snapshotTimeoutMillis: Long = 15_000L,
) {
  init {
    require(journalReplayPageEntries in 1..16_384)
    require(journalReplayPageBytes in 1L..64L * 1024L * 1024L)
    require(journalReplayMaxPagesPerRound in 1..256)
    require(journalReplayMaxRounds in 1..32)
    require(snapshotRetryCount in 1..8)
    require(snapshotTimeoutMillis in 1L..120_000L)
  }
}
