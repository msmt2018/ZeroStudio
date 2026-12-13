package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Produces a bounded minimap overview from an immutable document snapshot.
 *
 * The producer samples at most [maxSamples] logical-line buckets and reads only a bounded
 * prefix from one representative line per bucket. It never walks every line, retains source
 * text, owns the supplied snapshot, or creates a document-sized intermediate buffer.
 *
 * Syntax-aware coloring is supplied by [classifier]; the renderer remains independent of
 * language/tokenizer implementations.
 */
class EditorMinimapSampleProducer(
  private val classifier: EditorMinimapLineClassifier,
  private val maxSamples: Int = DEFAULT_MAX_SAMPLES,
  private val maxBytesPerSample: Int = DEFAULT_MAX_BYTES_PER_SAMPLE,
  private val maxTotalReadBytes: Long = DEFAULT_MAX_TOTAL_READ_BYTES,
) {
  init {
    require(maxSamples in 1..EditorMinimapModel.MAX_SAMPLES)
    require(maxBytesPerSample > 0)
    require(maxTotalReadBytes > 0L)
  }

  /**
   * Builds a document-version-bound model using evenly distributed representative lines.
   *
   * Empty logical lines still produce a vertical sample bucket, but do not trigger a text read.
   * A truncated prefix is explicitly reported to the classifier so it can avoid treating the
   * sampled text as a complete logical line.
   */
  suspend fun produce(snapshot: DocumentSnapshot): EditorMinimapModel {
    val documentVersion = snapshot.version
    val totalLogicalLines = snapshot.lineCount
    require(totalLogicalLines > 0L) { "A text document must contain at least one logical line" }

    val sampleCount = minOf(
      totalLogicalLines,
      maxSamples.toLong(),
      maxTotalReadBytes,
    ).toInt()
    val perSampleByteBudget = minOf(
      maxBytesPerSample.toLong(),
      maxTotalReadBytes / sampleCount.toLong(),
    ).toInt()
    check(perSampleByteBudget > 0)

    val samples = ArrayList<EditorMinimapSample>(sampleCount)
    val context = currentCoroutineContext()
    var totalReadBytes = 0L
    var totalSegments = 0

    for (sampleIndex in 0 until sampleCount) {
      context.ensureActive()
      val firstLine = scaledBoundary(totalLogicalLines, sampleIndex, sampleCount)
      val endLineExclusive = scaledBoundary(totalLogicalLines, sampleIndex + 1, sampleCount)
      check(endLineExclusive > firstLine)
      val representativeLine = firstLine + (endLineExclusive - firstLine) / 2L

      val lineStart = snapshot.offsetAt(
        TextCoordinate(representativeLine, 0L, TextCoordinateEncoding.UTF16),
      ).byteOffset
      val lineEnd = if (representativeLine + 1L < totalLogicalLines) {
        snapshot.offsetAt(
          TextCoordinate(representativeLine + 1L, 0L, TextCoordinateEncoding.UTF16),
        ).byteOffset
      } else {
        snapshot.byteLength
      }
      require(lineStart in 0L..snapshot.byteLength && lineEnd in lineStart..snapshot.byteLength) {
        "Snapshot returned invalid logical-line byte boundaries"
      }

      val segments = if (lineStart == lineEnd) {
        classifier.classify(representativeLine, "", isTruncated = false)
      } else {
        val requestedEnd = if (lineEnd - lineStart > perSampleByteBudget.toLong()) {
          Math.addExact(lineStart, perSampleByteBudget.toLong())
        } else {
          lineEnd
        }
        val requestedRange = TextRange(TextOffset(lineStart), TextOffset(requestedEnd))
        val chunk = snapshot.readBounded(requestedRange, perSampleByteBudget)
        require(chunk.range.start.byteOffset == lineStart &&
          chunk.range.end.byteOffset in lineStart..requestedEnd &&
          chunk.range.length <= perSampleByteBudget.toLong() &&
          chunk.text.length <= perSampleByteBudget) {
          "Snapshot returned a minimap sample outside the requested byte budget"
        }
        totalReadBytes = Math.addExact(totalReadBytes, chunk.range.length)
        check(totalReadBytes <= maxTotalReadBytes) {
          "Minimap sampling exceeded its aggregate read budget"
        }

        val truncated = requestedEnd < lineEnd || !chunk.isComplete ||
          chunk.range.end.byteOffset < requestedEnd
        val lineText = chunk.text.removeLineTerminator()
        classifier.classify(representativeLine, lineText, truncated)
      }

      require(segments.size <= EditorMinimapModel.MAX_SEGMENTS_PER_SAMPLE) {
        "Minimap classifier returned too many horizontal segments"
      }
      totalSegments = Math.addExact(totalSegments, segments.size)
      require(totalSegments <= EditorMinimapModel.MAX_SEGMENTS) {
        "Minimap classifier exceeded the aggregate horizontal segment budget"
      }
      samples += EditorMinimapSample(firstLine, endLineExclusive, segments)
    }

    return EditorMinimapModel(
      documentVersion = documentVersion,
      totalLogicalLines = totalLogicalLines,
      samples = samples,
      documentId = snapshot.documentId,
    )
  }

  private fun scaledBoundary(total: Long, index: Int, count: Int): Long {
    val divisor = count.toLong()
    val quotient = total / divisor
    val remainder = total % divisor
    return Math.addExact(
      Math.multiplyExact(quotient, index.toLong()),
      (remainder * index.toLong()) / divisor,
    )
  }

  private fun String.removeLineTerminator(): String = when {
    endsWith("\r\n") -> dropLast(2)
    endsWith("\n") || endsWith("\r") -> dropLast(1)
    else -> this
  }

  companion object {
    const val DEFAULT_MAX_SAMPLES: Int = 2 * 1024
    const val DEFAULT_MAX_BYTES_PER_SAMPLE: Int = 256
    const val DEFAULT_MAX_TOTAL_READ_BYTES: Long = 2L * 1024L * 1024L
  }
}

/**
 * Converts one bounded representative line prefix into horizontal minimap color bands.
 *
 * Implementations should be deterministic and side-effect-free. [isTruncated] is true when the
 * supplied prefix does not cover the complete logical line.
 */
fun interface EditorMinimapLineClassifier {
  fun classify(
    logicalLine: Long,
    textPrefix: String,
    isTruncated: Boolean,
  ): List<EditorMinimapSegment>
}
