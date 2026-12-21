package com.zerostudio.idea.editor.language.file

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.language.LanguageDescriptor

/** Creates PSI-facing file views from host-owned document snapshot leases. */
class ProgramFileViewProviderFactory {
  fun create(
    source: DocumentSource,
    language: LanguageDescriptor,
    snapshot: DocumentSnapshot,
  ): ProgramFileViewProvider {
    require(source.uri.isAbsolute) { "Document source URI must be absolute: ${source.uri}" }
    return ProgramFileViewProvider(
      ProgramFile(
        source = source,
        language = language,
        snapshot = snapshot,
      )
    )
  }
}
