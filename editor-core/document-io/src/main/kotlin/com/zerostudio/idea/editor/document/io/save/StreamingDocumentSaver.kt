package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle
import com.zerostudio.idea.editor.document.io.encoding.TextEncoderPipeline
import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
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
    val stream = output.outputStream()
    val session = encoder.session(stream, plan.charset, plan.bom, plan.replaceUnmappable)
    var offset = 0L
    var lineIndex = 0L
    var outputCharacters = 0L
    val pendingWhitespace = StringBuilder()
    var currentLineHasContent = false
    try {
      onProgress?.invoke(SaveProgress(SaveStage.SNAPSHOT, 0L, 0L, snapshot.byteLength))
      while (offset < snapshot.byteLength) {
        coroutineContext.ensureActive()
        val chunk = snapshot.read(
          TextRange(TextOffset(offset), TextOffset(snapshot.byteLength)),
          readBufferBytes,
        )
        check(chunk.range.end.byteOffset > offset) { "Snapshot reader made no forward progress" }
        val transformed = transformChunk(
          chunk.text, plan, lineIndex, pendingWhitespace,
          currentLineHasContent,
        )
        lineIndex = transformed.nextLineIndex
        currentLineHasContent = transformed.currentLineHasContent
        session.write(transformed.text)
        outputCharacters = Math.addExact(outputCharacters, transformed.text.length.toLong())
        offset = chunk.range.end.byteOffset
        onProgress?.invoke(SaveProgress(SaveStage.SERIALIZING, offset, session.bytesWritten, snapshot.byteLength))
      }
      if (plan.insertFinalNewline == true && !snapshotEndsWithNewline(snapshot, readBufferBytes)) {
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

  private data class TransformResult(
    val text: String,
    val nextLineIndex: Long,
    val currentLineHasContent: Boolean,
  )

  private fun transformChunk(
    source: String,
    plan: DocumentSerializationPlan,
    startingLine: Long,
    pendingWhitespace: StringBuilder,
    initialLineHasContent: Boolean,
  ): TransformResult {
    val out = StringBuilder(source.length + 32)
    var lineIndex = startingLine
    var lineHasContent = initialLineHasContent
    for (character in source) {
      if (character == '\n') {
        if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
        pendingWhitespace.clear()
        val kind = plan.lineEndingMap?.takeIf { lineIndex < it.lineTerminatorCount }?.kindAt(lineIndex)
          ?: plan.defaultLineEnding
        out.append(kind.sequence)
        lineIndex++
        lineHasContent = false
      } else if (plan.trimTrailingWhitespace && character.isWhitespace()) {
        pendingWhitespace.append(character)
        check(pendingWhitespace.length <= plan.maximumPendingWhitespaceChars) {
          "Trailing whitespace run exceeds configured bounded serialization buffer"
        }
      } else {
        if (pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
        pendingWhitespace.clear()
        out.append(character)
        lineHasContent = true
      }
    }
    if (!plan.trimTrailingWhitespace && pendingWhitespace.isNotEmpty()) out.append(pendingWhitespace)
    if (source.endsWith('\n')) pendingWhitespace.clear()
    return TransformResult(out.toString(), lineIndex, lineHasContent)
  }

  private suspend fun snapshotEndsWithNewline(snapshot: DocumentSnapshot, maxBytes: Int): Boolean {
    if (snapshot.byteLength == 0L) return false
    val start = maxOf(0L, snapshot.byteLength - maxBytes.toLong())
    val chunk = snapshot.read(TextRange(TextOffset(start), TextOffset(snapshot.byteLength)), maxBytes)
    return chunk.text.endsWith("\n")
  }
}