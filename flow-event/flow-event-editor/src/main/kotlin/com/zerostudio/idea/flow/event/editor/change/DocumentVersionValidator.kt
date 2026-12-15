package com.zerostudio.idea.flow.event.editor.change
import com.zerostudio.idea.flow.event.editor.model.*
public object DocumentVersionValidator {
 public fun validate(current: DocumentCursor, change: DocumentChange): Result {
  if (change.sequence <= current.sequence) return Result.Duplicate
  val seq = current.sequence.next()
  if (change.sequence != seq) return Result.SequenceGap(seq, change.sequence)
  if (change.beforeRevision != current.revision) return Result.RevisionMismatch(current.revision, change.beforeRevision)
  val rev = current.revision.next()
  if (change.afterRevision != rev) return Result.InvalidRevisionStep(rev, change.afterRevision)
  return Result.Accept
 }
 public sealed interface Result {
  public data object Accept : Result
  public data object Duplicate : Result
  public data class SequenceGap(public val expected: DocumentSequence, public val actual: DocumentSequence) : Result
  public data class RevisionMismatch(public val expected: DocumentRevision, public val actual: DocumentRevision) : Result
  public data class InvalidRevisionStep(public val expected: DocumentRevision, public val actual: DocumentRevision) : Result
 }
}