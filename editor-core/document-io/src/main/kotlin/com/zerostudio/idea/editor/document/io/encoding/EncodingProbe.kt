package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.EncodingDetectionInput
import com.zerostudio.idea.editor.api.encoding.EncodingDetectionReport
import com.zerostudio.idea.editor.api.encoding.EncodingDetectionOptions
import com.zerostudio.idea.editor.api.encoding.TextEncodingDetectionService
import com.zerostudio.idea.editor.document.io.api.DocumentInputHandle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.PushbackInputStream

data class EncodingProbeResult(
  val input: PushbackInputStream,
  val report: EncodingDetectionReport,
)

class EncodingProbe(
  private val detectionService: TextEncodingDetectionService,
  private val options: EncodingDetectionOptions = EncodingDetectionOptions(),
  private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  suspend fun probe(handle: DocumentInputHandle): EncodingProbeResult = withContext(dispatcher) {
    val input = PushbackInputStream(handle.stream, EncodingDetectionInput.MAX_SAMPLE_BYTES)
    val sample = ByteArray(EncodingDetectionInput.MAX_SAMPLE_BYTES)
    var count = 0
    var eof = false
    while (count < sample.size) {
      val read = input.read(sample, count, sample.size - count)
      when {
        read < 0 -> { eof = true; break }
        read == 0 -> {
          val single = input.read()
          if (single < 0) { eof = true; break }
          sample[count++] = single.toByte()
        }
        else -> count += read
      }
    }
    if (count > 0) input.unread(sample, 0, count)
    val knownTotal = handle.metadata.byteLength
    val complete = eof || (knownTotal != null && knownTotal == count.toLong())
    val total = when {
      knownTotal == null && eof -> count.toLong()
      knownTotal == null -> Long.MAX_VALUE
      else -> maxOf(knownTotal, count.toLong())
    }
    val detection = detectionService.detect(
      EncodingDetectionInput(
        sample = sample.copyOf(count),
        totalByteLength = total,
        isCompleteSample = complete && total == count.toLong(),
        fileName = handle.metadata.displayName,
      ),
      options,
    )
    EncodingProbeResult(input, detection)
  }
}