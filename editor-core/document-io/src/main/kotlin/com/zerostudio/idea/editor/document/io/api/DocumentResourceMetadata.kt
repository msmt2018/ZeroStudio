package com.zerostudio.idea.editor.document.io.api

import java.net.URI

data class DocumentResourceMetadata(
  val uri: URI,
  val displayName: String? = null,
  val mimeType: String? = null,
  val byteLength: Long? = null,
  val modifiedAtMillis: Long? = null,
  val providerRevision: DocumentProviderRevision? = null,
  val isReadOnly: Boolean = false,
) {
  init {
    require(byteLength == null || byteLength >= 0L)
    require(modifiedAtMillis == null || modifiedAtMillis >= 0L)
  }
}