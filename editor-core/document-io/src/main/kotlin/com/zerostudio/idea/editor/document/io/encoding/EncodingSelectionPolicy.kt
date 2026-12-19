package com.zerostudio.idea.editor.document.io.encoding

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
  ): EncodingSelection {
    val requested = explicitHint ?: projectDefault
    if (requested != null) {
      val found = registry.resolve(requested.canonicalName)
      return when (found) {
        is TextEncodingResolution.Found -> EncodingSelection(found.descriptor.id, false, "explicit")
        is TextEncodingResolution.Ambiguous -> EncodingSelection(null, true, "ambiguous-explicit-hint")
        is TextEncodingResolution.Unsupported -> EncodingSelection(null, true, "unsupported-explicit-hint")
      }
    }
    val recommended = report.recommended
    return if (recommended != null && registry.find(recommended) != null) {
      EncodingSelection(recommended, false, "detector-recommendation")
    } else {
      EncodingSelection(null, true, "detection-is-ambiguous")
    }
  }
}