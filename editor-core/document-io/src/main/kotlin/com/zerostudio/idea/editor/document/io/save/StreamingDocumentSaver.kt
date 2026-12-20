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
      var lineIndex = 0L
      var lastChunkEndedWithNewline = false
      val pendingWhitespace = StringBuilder()
      onProgress?.invoke(SaveProgress(SaveStage.SNAPSHOT, 0L, 0L, snapshot.byteLength))
      while (offset < snapshot.byteLength) {
        coroutineContext.ensureActive()
        val chunk = snapshot.read(
          TextRange(TextOffset(offset), TextOffset(snapshot.byteLength)),
          readBufferBytes,
        )
        check(chunk.range.end.byteOffset > offset) { "Snapshot reader made no forward progress" }
        val transformed = transformChunk(chunk.text, plan, lineIndex, pendingWhitespace)
        lineIndex = transformed.nextLineIndex
        lastChunkEndedWithNewline = chunk.text.endsWith("\n")
        session.write(transformed.text)
        offset = chunk.range.end.byteOffset
        onProgress?.invoke(SaveProgress(SaveStage.SERIALIZING, offset, session.bytesWritten, snapshot.byteLength))
      }
      val hasFinalNewline = snapshot.byteLength > 0L && lastChunkEndedWithNewline
      if (plan.insertFinalNewline == true && !hasFinalNewline) {
        pendingWhitespace.clear()
        session.write(plan.defaultLineEnding.sequence)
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

  private data class TransformResult(val text: String, val nextLineIndex: Long)

  private fun transformChunk(
    source: String,
    plan: DocumentSerializationPlan,
    startingLine: Long,
    pendingWhitespace: StringBuilder,
  ): TransformResult {
    val out = StringBuilder(source.length + 32)
    var lineIndex = startingLine
    for (character in source) {
      when {
        character == '\n' -> {
          if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
          pendingWhitespace.clear()
          val kind = plan.lineEndingMap?.takeIf { lineIndex < it.lineTerminatorCount }?.kindAt(lineIndex)
            ?: plan.defaultLineEnding
          out.append(kind.sequence)
          lineIndex++
        }
        plan.trimTrailingWhitespace && character.isWhitespace() -> {
          pendingWhitespace.append(character)
          check(pendingWhitespace.length <= plan.maximumPendingWhitespaceChars) {
            "Trailing whitespace run exceeds configured bounded serialization buffer"
          }
        }
        else -> {
          if (pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
          pendingWhitespace.clear()
          out.append(character)
        }
      }
    }
    if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
    return TransformResult(out.toString(), lineIndex)
  }
}