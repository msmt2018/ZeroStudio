package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** SHA-256 digest of event metadata, inline text and external payload content-digest references; external bytes are verified by ChangePayloadStore. */
public data class JournalIntegrity(
  public val algorithm: String,
  public val hexDigest: String,
) {
  init {
    require(algorithm == ALGORITHM)
    require(hexDigest.length == 64 && hexDigest.all { it in '0'..'9' || it in 'a'..'f' })
  }

  public companion object {
    public const val ALGORITHM: String = "SHA-256"

    public fun compute(change: DocumentChange): JournalIntegrity {
      val digest = MessageDigest.getInstance(ALGORITHM)
      fun put(value: String) {
        digest.update(value.toByteArray(StandardCharsets.UTF_8))
        digest.update(0.toByte())
      }

      put(change.documentId.value)
      put(change.streamGeneration.value.toString())
      put(change.sequence.value.toString())
      put(change.beforeRevision.value.toString())
      put(change.afterRevision.value.toString())
      put(change.transactionId.value)
      put(change.projectId?.value.orEmpty())
      put(change.operationId?.value.orEmpty())
      put(change.sourceEditorInstanceId?.value.orEmpty())
      put(change.origin.name)
      put(change.isFullReplacement.toString())
      change.edits.forEach { edit ->
        put(edit.range.start.toString())
        put(edit.range.endExclusive.toString())
        put(edit.insertedByteLength.toString())
        edit.inlineReplacement?.let(::put)
        edit.payloadReference?.let {
          put(it.resourceId.value)
          put(it.byteLength.toString())
          put(it.contentDigest)
          put(it.contentType.name)
        }
      }
      change.editBatchReference?.let {
        put(it.resourceId.value)
        put(it.byteLength.toString())
        put(it.contentDigest)
        put(it.contentType.name)
      }
      change.changedRangesAfterCommit.forEach {
        put(it.start.toString())
        put(it.endExclusive.toString())
      }
      val hex = digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
      return JournalIntegrity(ALGORITHM, hex)
    }
  }
}
