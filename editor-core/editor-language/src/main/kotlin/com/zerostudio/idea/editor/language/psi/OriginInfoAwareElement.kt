package com.zerostudio.idea.editor.language.psi

/** Optional non-localized provenance information for generated or transformed elements. */
interface OriginInfoAwareElement {
  fun getOriginInfo(): String?
}
