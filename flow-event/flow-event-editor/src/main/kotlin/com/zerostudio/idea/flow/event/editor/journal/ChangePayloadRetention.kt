package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.ChangePayloadReference
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Pins immutable external payloads for as long as a journal record remains replayable. */
public interface ChangePayloadRetentionStore {
  public suspend fun retain(reference: ChangePayloadReference): ChangePayloadRetentionLease?
}

/** One journal-owned pin on an immutable external payload. */
public interface ChangePayloadRetentionLease : AutoCloseable {
  public val reference: ChangePayloadReference
  override fun close()
}

/** Returns unique references and rejects conflicting metadata for a reused resource ID. */
internal fun DocumentChange.journalPayloadReferences(): List<ChangePayloadReference> {
  val byResource = LinkedHashMap<String, ChangePayloadReference>()
  fun add(reference: ChangePayloadReference) {
    val previous = byResource.putIfAbsent(reference.resourceId.value, reference)
    require(previous == null || previous == reference) {
      "One transaction references conflicting payload metadata for resource ${reference.resourceId.value}"
    }
  }
  edits.mapNotNull { it.payloadReference }.forEach(::add)
  editBatchReference?.let(::add)
  return byResource.values.toList()
}
