package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange

/** Host contract for language injection without IntelliJ's injected PSI/view-provider machinery. */
interface PsiLanguageInjectionHost : PsiElement {
  fun injectionPlaces(): List<PsiInjectionPlace>
  fun createLiteralTextEscaper(): PsiLiteralTextEscaper
}

/** Mapping from an injected fragment range to its host source range. */
data class PsiInjectionPlace(
  val hostRange: TextRange,
  val prefix: String = "",
  val suffix: String = "",
) {
  init {
    require(hostRange.end.byteOffset > hostRange.start.byteOffset)
  }
}

/**
 * Converts host text to injected text and maps offsets back to host byte offsets.
 * Implementations must preserve UTF-8 byte-coordinate semantics.
 */
interface PsiLiteralTextEscaper {
  fun decode(hostText: CharSequence): CharSequence

  fun getOffsetInHost(
    decodedOffset: Int,
    hostText: CharSequence,
    decodedText: CharSequence = decode(hostText),
  ): Long?

  fun isOneLine(): Boolean = false
}

/** Explicit injected-file descriptor; the host and injected revisions must be tracked separately. */
data class PsiInjectedFileDescriptor(
  val hostElementId: com.zerostudio.idea.editor.language.api.ElementId,
  val languageId: String,
  val hostRange: TextRange,
  val prefix: String,
  val suffix: String,
  val decodedText: CharSequence,
) {
  init {
    require(languageId.isNotBlank())
    require(!hostRange.isEmpty)
  }
}

/** Resolves injection descriptors from a host; parsing remains the frontend adapter's responsibility. */
fun interface PsiLanguageInjectionService {
  fun injections(host: PsiLanguageInjectionHost): List<PsiInjectedFileDescriptor>
}
