package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.EncodingDetectionEvidence
import com.zerostudio.idea.editor.api.encoding.EncodingDetectionReport
import com.zerostudio.idea.editor.api.encoding.TextEncodingRegistry
import com.zerostudio.idea.editor.api.encoding.TextEncodingResolution
import com.zerostudio.idea.editor.api.model.TextEncodingId

data class EncodingSelection(
  val encoding: TextEncodingId?,
  val requiresConfirmation: Boolean,
  val reason: String,
)

class EncodingSelectionPolicy(private val registry: TextEncodingRegistry) {
  fun select(
    report: EncodingDetectionReport,
    explicitHint: TextEncodingId? = null,
    projectDefault: TextEncodingId? = null,
    allowHeuristicDetection: Boolean = true,
  ): EncodingSelection {
    if (explicitHint != null) return resolveHint(explicitHint, "explicit")
    val bomCandidate = report.candidates.firstOrNull { EncodingDetectionEvidence.BOM in it.evidence }
    if (bomCandidate != null) {
      return if (bomCandidate.isSupported && registry.find(bomCandidate.encoding) != null) {
        EncodingSelection(bomCandidate.encoding, false, "byte-order-mark")
      } else {
        EncodingSelection(null, true, "bom-encoding-unavailable")
      }
    }
    if (allowHeuristicDetection) {
      val recommended = report.recommended
      if (recommended != null && registry.find(recommended) != null) {
        return EncodingSelection(recommended, false, "detector-recommendation")
      }
      val topCandidate = report.candidates.firstOrNull()
      if (topCandidate != null) {
        val matchesDefault = projectDefault != null &&
          topCandidate.encoding.canonicalName.equals(projectDefault.canonicalName, ignoreCase = true)
        return if (matchesDefault && topCandidate.isSupported && registry.find(topCandidate.encoding) != null) {
          EncodingSelection(topCandidate.encoding, false, "detector-matched-default")
        } else {
          // Do not silently override non-default statistical/heuristic candidates with projectDefault.
          EncodingSelection(null, true, "detection-is-ambiguous")
        }
      }
    }
    if (projectDefault != null) return resolveHint(projectDefault, "project-default")
    return EncodingSelection(
      null,
      true,
      if (allowHeuristicDetection) "detection-is-ambiguous" else "automatic-detection-disabled",
    )
  }

  private fun resolveHint(id: TextEncodingId, reason: String): EncodingSelection =
    when (val result = registry.resolve(id.canonicalName)) {
      is TextEncodingResolution.Found -> EncodingSelection(result.descriptor.id, false, reason)
      is TextEncodingResolution.Ambiguous -> EncodingSelection(null, true, "ambiguous-$reason")
      is TextEncodingResolution.Unsupported -> EncodingSelection(null, true, "unsupported-$reason")
    }
}