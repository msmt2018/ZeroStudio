package com.zerostudio.idea.editor.document.io.recovery

data class RecoveryRetentionPolicy(
  val maximumJournalBytesPerDocument: Long = 64L * 1024L * 1024L,
  val maximumTotalBytes: Long = 512L * 1024L * 1024L,
  val maximumSessions: Int = 100,
  val maximumAgeMillis: Long = 30L * 24L * 60L * 60L * 1000L,
) {
  init {
    require(maximumJournalBytesPerDocument > 0L && maximumTotalBytes > 0L)
    require(maximumSessions > 0 && maximumAgeMillis > 0L)
  }
}

data class RecoverySessionUsage(
  val sessionId: String,
  val bytes: Long,
  val lastModifiedAtMillis: Long,
  val isActive: Boolean,
  val hasValidCheckpoint: Boolean,
) {
  init { require(sessionId.isNotBlank() && bytes >= 0L && lastModifiedAtMillis >= 0L) }
}

class RecoveryRetentionManager(private val policy: RecoveryRetentionPolicy = RecoveryRetentionPolicy()) {
  fun selectForRemoval(
    sessions: Collection<RecoverySessionUsage>,
    nowMillis: Long = System.currentTimeMillis(),
  ): List<String> {
    require(nowMillis >= 0L)
    val protected = sessions.filter { it.isActive || it.hasValidCheckpoint }
    val candidates = sessions.filterNot { it.isActive }
      .sortedBy { it.lastModifiedAtMillis }
    val result = ArrayList<String>()
    var total = sessions.sumOf { it.bytes }
    var count = sessions.size
    for (candidate in candidates) {
      val tooOld = nowMillis - candidate.lastModifiedAtMillis > policy.maximumAgeMillis
      val tooMany = count > policy.maximumSessions
      val tooLarge = total > policy.maximumTotalBytes
      val tooLargeForDocument = candidate.bytes > policy.maximumJournalBytesPerDocument
      if ((tooOld || tooMany || tooLarge || tooLargeForDocument) &&
        protected.none { it.sessionId == candidate.sessionId }) {
        result += candidate.sessionId
        total -= candidate.bytes
        count--
      }
    }
    return result
  }
}