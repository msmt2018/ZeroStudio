package com.zerostudio.idea.editor.document.io.android

import android.net.Uri
import com.zerostudio.idea.editor.api.document.DocumentSource
import java.net.URI

object AndroidUriDocumentSourceMapper {
  fun toDocumentSource(uri: Uri, displayName: String? = null, mimeType: String? = null): DocumentSource =
    DocumentSource(URI(uri.toString()), displayName, mimeType)

  fun toAndroidUri(source: DocumentSource): Uri = Uri.parse(source.uri.toString())
}