package com.zerostudio.idea.editor.document.io.metadata

data class FinalNewlineMetadata(
  val originalHadFinalNewline: Boolean,
  val outputOverride: Boolean? = null,
) {
  val outputHasFinalNewline: Boolean get() = outputOverride ?: originalHadFinalNewline
}