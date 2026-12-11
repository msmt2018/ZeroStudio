package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId

enum class EncodingDetectionEvidence {
  BOM,
  VALID_BYTE_SEQUENCE,
  STATISTICAL_MODEL,
  LANGUAGE_MODEL,
  FILE_SIGNATURE,
  USER_HINT,
  ASCII_COMPATIBILITY,
}

class EncodingDetectionInput(
  sample: ByteArray,
  val totalByteLength: Long,
  val isCompleteSample: Boolean,
  val fileName: String? = null,
  val languageHint: String? = null,
  val preferredEncoding: TextEncodingId? = null,
) {
  private val sampleBytes = sample.copyOf()
  val sampleSize: Int get() = sampleBytes.size

  init {
    require(totalByteLength >= 0L)
    require(sampleBytes.size.toLong() <= totalByteLength)
    require(sampleBytes.size <= MAX_SAMPLE_BYTES) {
      "Encoding detection samples are bounded to $MAX_SAMPLE_BYTES bytes"
    }
    require(!isCompleteSample || sampleBytes.size.toLong() == totalByteLength)
  }

  fun copySample(): ByteArray = sampleBytes.copyOf()

  companion object {
    const val MAX_SAMPLE_BYTES = 1024 * 1024
  }
}

data class EncodingDetectionOptions(
  val maximumCandidates: Int = 8,
  val minimumConfidence: Double = 0.05,
  val automaticSelectionThreshold: Double = 0.90,
  val minimumSelectionMargin: Double = 0.15,
) {
  init {
    require(maximumCandidates > 0)
    require(minimumConfidence.isFinite() && minimumConfidence in 0.0..1.0)
    require(automaticSelectionThreshold.isFinite() &&
      automaticSelectionThreshold in 0.0..1.0)
    require(minimumSelectionMargin.isFinite() && minimumSelectionMargin in 0.0..1.0)
  }
}

data class EncodingDetectionCandidate(
  val encoding: TextEncodingId,
  val confidence: Double,
  val evidence: Set<EncodingDetectionEvidence>,
  val bom: TextBom = TextBom.NONE,
  val isLosslessForSample: Boolean? = null,
  /** False when the BOM is known but no installed codec can decode this encoding. */
  val isSupported: Boolean = true,
) {
  init {
    require(confidence.isFinite() && confidence in 0.0..1.0)
    require(evidence.isNotEmpty())
  }
}

data class EncodingDetectionReport(
  val candidates: List<EncodingDetectionCandidate>,
  val sampleSize: Int,
  val totalByteLength: Long,
  val isCompleteSample: Boolean,
  val detectedBom: TextBom,
  val recommended: TextEncodingId?,
  val requiresUserConfirmation: Boolean,
) {
  init {
    require(sampleSize >= 0)
    require(totalByteLength >= sampleSize.toLong())
    require(candidates.zipWithNext().all { (a, b) -> a.confidence >= b.confidence })
    require(recommended == null || candidates.any { it.encoding == recommended })
    require(!requiresUserConfirmation || recommended == null)
  }
}

interface EncodingDetectionProvider {
  val providerId: String

  suspend fun detect(
    input: EncodingDetectionInput,
    registry: TextEncodingRegistry,
  ): List<EncodingDetectionCandidate>
}

interface TextEncodingDetectionService {
  suspend fun detect(
    input: EncodingDetectionInput,
    options: EncodingDetectionOptions = EncodingDetectionOptions(),
  ): EncodingDetectionReport
}

/**
 * BOM detector. It reports unambiguous Unicode byte-order marks even when the matching codec is
 * unavailable on this runtime; such candidates are explicitly marked unsupported. It deliberately
 * does not guess legacy encodings when no BOM is present.
 */
class BomEncodingDetectionProvider : EncodingDetectionProvider {
  override val providerId: String = "bom"

  override suspend fun detect(
    input: EncodingDetectionInput,
    registry: TextEncodingRegistry,
  ): List<EncodingDetectionCandidate> {
    val bytes = input.copySample()
    val match = when {
      bytes.startsWith(0x00, 0x00, 0xFE, 0xFF) ->
        TextBom.UTF_32_BE to "UTF-32BE"
      bytes.startsWith(0xFF, 0xFE, 0x00, 0x00) ->
        TextBom.UTF_32_LE to "UTF-32LE"
      bytes.startsWith(0xEF, 0xBB, 0xBF) ->
        TextBom.UTF_8 to "UTF-8"
      bytes.startsWith(0xFE, 0xFF) ->
        TextBom.UTF_16_BE to "UTF-16BE"
      bytes.startsWith(0xFF, 0xFE) ->
        TextBom.UTF_16_LE to "UTF-16LE"
      else -> return emptyList()
    }
    val descriptor = (registry.resolve(match.second) as? TextEncodingResolution.Found)
      ?.descriptor
    val encodingId = descriptor?.id ?: TextEncodingId(match.second)
    return listOf(
      EncodingDetectionCandidate(
        encoding = encodingId,
        confidence = 1.0,
        evidence = setOf(EncodingDetectionEvidence.BOM),
        bom = match.first,
        isLosslessForSample = null,
        isSupported = descriptor != null,
      ),
    )
  }

  private fun ByteArray.startsWith(vararg expected: Int): Boolean {
    if (size < expected.size) return false
    return expected.indices.all { (this[it].toInt() and 0xFF) == expected[it] }
  }
}

/**
 * Strict UTF-8 validator for BOM-less input. ASCII-only data is intentionally ignored because it
 * is byte-for-byte valid in many legacy encodings and therefore provides no distinguishing signal.
 * A valid non-ASCII sample is reported as evidence, not treated as absolute proof.
 */
class StrictUtf8EncodingDetectionProvider : EncodingDetectionProvider {
  override val providerId: String = "strict-utf8"

  override suspend fun detect(
    input: EncodingDetectionInput,
    registry: TextEncodingRegistry,
  ): List<EncodingDetectionCandidate> {
    val descriptor = (registry.resolve("UTF-8") as? TextEncodingResolution.Found)
      ?.descriptor ?: return emptyList()
    val bytes = input.copySample()
    if (bytes.none { (it.toInt() and 0x80) != 0 }) return emptyList()

    val decoder = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
      .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
      .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    val source = java.nio.ByteBuffer.wrap(bytes)
    val output = java.nio.CharBuffer.allocate(bytes.size + 1)
    val result = decoder.decode(source, output, input.isCompleteSample)
    if (result.isError) return emptyList()
    if (input.isCompleteSample) {
      val flush = decoder.flush(output)
      if (flush.isError) return emptyList()
    }

    return listOf(
      EncodingDetectionCandidate(
        encoding = descriptor.id,
        confidence = 0.82,
        evidence = setOf(EncodingDetectionEvidence.VALID_BYTE_SEQUENCE),
        isLosslessForSample = true.takeIf { input.isCompleteSample },
      ),
    )
  }
}

/**
 * Combines independently implemented detectors. Candidates are merged by canonical encoding
 * name; the strongest confidence is retained and all evidence is preserved.
 */
class CompositeTextEncodingDetectionService(
  private val registry: TextEncodingRegistry,
  providers: Collection<EncodingDetectionProvider>,
) : TextEncodingDetectionService {
  private val providers = providers.toList()

  init {
    require(this.providers.map { it.providerId }.distinct().size == this.providers.size) {
      "Encoding detector provider IDs must be unique"
    }
  }

  override suspend fun detect(
    input: EncodingDetectionInput,
    options: EncodingDetectionOptions,
  ): EncodingDetectionReport {
    val candidates = linkedMapOf<String, EncodingDetectionCandidate>()
    providers.forEach { provider ->
      provider.detect(input, registry).forEach { candidate ->
        require(!candidate.isSupported || registry.find(candidate.encoding) != null) {
          "Detector ${provider.providerId} marked an unregistered encoding as supported: ${candidate.encoding}"
        }
        val key = candidate.encoding.canonicalName.lowercase()
        val previous = candidates[key]
        candidates[key] = if (previous == null) candidate else previous.copy(
          confidence = maxOf(previous.confidence, candidate.confidence),
          evidence = previous.evidence + candidate.evidence,
          bom = if (candidate.bom != TextBom.NONE) candidate.bom else previous.bom,
          isLosslessForSample = previous.isLosslessForSample ?: candidate.isLosslessForSample,
          isSupported = previous.isSupported || candidate.isSupported,
        )
      }
    }

    val ranked = candidates.values
      .filter { it.confidence >= options.minimumConfidence }
      .sortedWith(compareByDescending<EncodingDetectionCandidate> { it.confidence }
        .thenBy { it.encoding.canonicalName })
      .take(options.maximumCandidates)

    val first = ranked.firstOrNull()
    val second = ranked.getOrNull(1)
    val margin = if (first == null) 0.0 else first.confidence - (second?.confidence ?: 0.0)
    val canRecommend = first != null && first.isSupported &&
      first.confidence >= options.automaticSelectionThreshold &&
      margin >= options.minimumSelectionMargin
    val bom = ranked.firstOrNull { EncodingDetectionEvidence.BOM in it.evidence }?.bom
      ?: TextBom.NONE

    return EncodingDetectionReport(
      candidates = ranked,
      sampleSize = input.sampleSize,
      totalByteLength = input.totalByteLength,
      isCompleteSample = input.isCompleteSample,
      detectedBom = bom,
      recommended = first?.encoding.takeIf { canRecommend },
      requiresUserConfirmation = !canRecommend,
    )
  }
}
