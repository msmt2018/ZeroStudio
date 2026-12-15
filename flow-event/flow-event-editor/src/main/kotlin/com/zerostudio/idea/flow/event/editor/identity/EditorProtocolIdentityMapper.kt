package com.zerostudio.idea.flow.event.editor.identity

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId

/**
 * Converts existing editor-api primitive identities at the module boundary without depending on
 * the Android editor-api artifact. Callers pass the value owned by the authoritative editor API.
 */
public object EditorProtocolIdentityMapper {
  public fun documentId(value: String): DocumentId = DocumentId(value)

  public fun projectId(value: String): ProjectId = ProjectId(value)

  public fun editorInstanceId(value: String): EditorInstanceId = EditorInstanceId(value)

  public fun operationId(value: String): OperationId = OperationId(value)

  public fun documentRevision(value: Long): DocumentRevision = DocumentRevision(value)

  public fun transactionId(value: String): TransactionId = TransactionId(value)
}
