package com.zerostudio.idea.editor.document.io.recovery

data class RecoverySessionDescriptor(
  val sessionId: String,
  val documentId: String,
  val sourceUri: String,
  val lastSequence: Long,
  val lastVersion: Long?,
  val integrity: RecoveryIntegrityReport,
) 

interface RecoverySessionCatalog {
  suspend fun listSessions(): List<RecoverySessionDescriptor>
  suspend fun find(sessionId: String): RecoverySessionDescriptor?
}