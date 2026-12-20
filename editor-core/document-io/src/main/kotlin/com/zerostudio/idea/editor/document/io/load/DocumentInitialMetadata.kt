package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.LineEnding
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import com.zerostudio.idea.editor.document.io.metadata.LineEndingMap

data class DocumentInitialMetadata(
  val resource: DocumentResourceMetadata,
  val encoding: DocumentEncodingState,
  val detectedBom: TextBom,
  val lineEndingMap: LineEndingMap = LineEndingMap(emptyList()),
  val lineEndingCounts: Map<String, Long> = emptyMap(),
  val hasFinalNewline: Boolean? = null,
  val preserveMixedLineEndings: Boolean = true,
  /** SHA-256 of the exact source bytes consumed by the successful open operation. */
  val sourceFingerprintSha256: String? = null,
  val sourceFingerprintBytes: Long? = null,
) {
  init {
    require(sourceFingerprintSha256 == null || sourceFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
    require(sourceFingerprintBytes == null || sourceFingerprintBytes >= 0L)
    require((sourceFingerprintSha256 == null) == (sourceFingerprintBytes == null))
  }

  fun toDocumentMetadata(readOnly: Boolean): DocumentMetadata {
    val lineEnding = when {
      listOf("LF", "CRLF", "CR").count { (lineEndingCounts[it] ?: 0L) > 0L } > 1 -> LineEnding.MIXED
      (lineEndingCounts["CRLF"] ?: 0L) > 0L -> LineEnding.CRLF
      (lineEndingCounts["CR"] ?: 0L) > 0L -> LineEnding.CR
      (lineEndingCounts["LF"] ?: 0L) > 0L -> LineEnding.LF
      else -> LineEnding.UNKNOWN
    }
    val legacyEncoding = when (encoding.sourceEncoding.canonicalName.uppercase()) {
      "UTF-8" -> if (encoding.sourceBom == TextBom.UTF_8) com.zerostudio.idea.editor.api.model.TextEncoding.UTF_8_BOM else com.zerostudio.idea.editor.api.model.TextEncoding.UTF_8
      "UTF-16LE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_16_LE
      "UTF-16BE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_16_BE
      "UTF-32LE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_32_LE
      "UTF-32BE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_32_BE
      else -> com.zerostudio.idea.editor.api.model.TextEncoding.UNKNOWN
    }
    return DocumentMetadata(
      encoding = legacyEncoding,
      lineEnding = lineEnding,
      hasFinalNewline = hasFinalNewline,
      isReadOnly = readOnly || resource.isReadOnly,
      sourceName = resource.displayName,
      textEncoding = encoding,
    )
  }

  fun withLineEndingStatistics(
    counts: Map<String, Long>,
    map: LineEndingMap,
    finalNewline: Boolean,
  ): DocumentInitialMetadata = copy(
    lineEndingCounts = counts,
    lineEndingMap = map,
    hasFinalNewline = finalNewline,
  )
}
