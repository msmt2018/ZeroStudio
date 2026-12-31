package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle
import com.zerostudio.idea.editor.document.io.encoding.TextEncoderPipeline
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class StreamingSaveResult(
  val snapshotVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val outputMetadata: com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata,
  val outputBytes: Long,
)

class StreamingDocumentSaver(
  private val encoder: TextEncoderPipeline = TextEncoderPipeline(),
  private val readBufferBytes: Int = 256 * 1024,
  private val committer: DocumentOutputCommitter = DocumentOutputCommitter(),
) {
  init { require(readBufferBytes > 0) }

  suspend fun save(
    snapshot: DocumentSnapshot,
    output: DocumentOutputHandle,
    plan: DocumentSerializationPlan,
    onProgress: ((SaveProgress) -> Unit)? = null,
  ): StreamingSaveResult {
    try {
      val stream = output.outputStream()
      val session = encoder.session(stream, plan.charset, plan.bom, plan.replaceUnmappable)
      var offset = 0L
      val state = TransformState()
      val pendingWhitespace = StringBuilder()
      onProgress?.invoke(SaveProgress(SaveStage.SNAPSHOT, 0L, 0L, snapshot.byteLength))
      while (offset < snapshot.byteLength) {
        coroutineContext.ensureActive()
        val chunk = snapshot.read(
          TextRange(TextOffset(offset), TextOffset(snapshot.byteLength)),
          readBufferBytes,
        )
        check(chunk.range.end.byteOffset > offset) { "Snapshot reader made no forward progress" }
        val transformed = transformChunk(chunk.text, plan, state, pendingWhitespace)
        session.write(transformed)
        offset = chunk.range.end.byteOffset
        onProgress?.invoke(SaveProgress(SaveStage.SERIALIZING, offset, session.bytesWritten, snapshot.byteLength))
      }

      if (state.pendingCr) {
        val tail = StringBuilder(4)
        emitLineEnding(tail, plan, state, pendingWhitespace)
        session.write(tail.toString())
        state.pendingCr = false
        state.endedWithNewline = true
      }

      val hasFinalNewline = snapshot.byteLength > 0L && state.endedWithNewline
      if (plan.insertFinalNewline == true && !hasFinalNewline) {
        if (plan.trimTrailingWhitespace) pendingWhitespace.clear()
        else if (pendingWhitespace.isNotEmpty()) {
          session.write(pendingWhitespace)
          pendingWhitespace.clear()
        }
        session.write(plan.defaultLineEnding.sequence)
      } else if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) {
        session.write(pendingWhitespace)
        pendingWhitespace.clear()
      }

      session.finish()
      onProgress?.invoke(SaveProgress(SaveStage.PREPARING, offset, session.bytesWritten, snapshot.byteLength))
      val metadata = committer.commit(output)
      onProgress?.invoke(SaveProgress(SaveStage.COMPLETED, offset, session.bytesWritten, snapshot.byteLength))
      return StreamingSaveResult(snapshot.version, metadata, session.bytesWritten)
    } catch (failure: Throwable) {
      committer.abortQuietly(output)
      throw failure
    }
  }

  private class TransformState(
    var lineIndex: Long = 0L,
    var pendingCr: Boolean = false,
    var endedWithNewline: Boolean = false,
  )

  private fun transformChunk(
    source: String,
    plan: DocumentSerializationPlan,
    state: TransformState,
    pendingWhitespace: StringBuilder,
  ): String {
    val out = StringBuilder(source.length + 32)
    for (character in source) {
      if (state.pendingCr) {
        state.pendingCr = false
        if (character == '\n') {
          emitLineEnding(out, plan, state, pendingWhitespace)
          state.endedWithNewline = true
          continue
        }
        emitLineEnding(out, plan, state, pendingWhitespace)
        state.endedWithNewline = true
      }

      when {
        character == '\r' -> {
          state.pendingCr = true
          state.endedWithNewline = false
        }
        character == '\n' -> {
          emitLineEnding(out, plan, state, pendingWhitespace)
          state.endedWithNewline = true
        }
        plan.trimTrailingWhitespace && character.isWhitespace() -> {
          pendingWhitespace.append(character)
          check(pendingWhitespace.length <= plan.maximumPendingWhitespaceChars) {
            "Trailing whitespace run exceeds configured bounded serialization buffer"
          }
          state.endedWithNewline = false
        }
        else -> {
          if (pendingWhitespace.isNotEmpty()) {
            out.append(pendingWhitespace)
            pendingWhitespace.clear()
          }
          out.append(character)
          state.endedWithNewline = false
        }
      }
    }
    return out.toString()
  }

  private fun emitLineEnding(
    out: StringBuilder,
    plan: DocumentSerializationPlan,
    state: TransformState,
    pendingWhitespace: StringBuilder,
  ) {
    if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) {
      out.append(pendingWhitespace)
    }
    pendingWhitespace.clear()
    val kind = plan.lineEndingMap?.takeIf { state.lineIndex < it.lineTerminatorCount }
      ?.kindAt(state.lineIndex)
      ?: plan.defaultLineEnding
    out.append(kind.sequence)
    state.lineIndex++
  }
}