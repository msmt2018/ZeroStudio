package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import java.net.URI
import java.util.Locale

/** Normalizes syntax without collapsing provider-specific resource identities. */
object ProviderIdentityNormalizer {
  fun normalize(source: DocumentSource): String = normalize(source.uri)

  fun normalize(uri: URI): String {
    require(uri.isAbsolute) { "Document URI must be absolute" }
    val value = uri.normalize()
    val scheme = value.scheme?.lowercase(Locale.ROOT)
      ?: throw IllegalArgumentException("Document URI has no scheme")
    if (value.isOpaque) {
      return "$scheme:${value.rawSchemeSpecificPart}" +
        (value.rawFragment?.let { "#$it" } ?: "")
    }
    val host = value.host
    if (host == null) {
      return buildString {
        append(scheme).append(':')
        append(value.rawSchemeSpecificPart.substringBefore('#'))
        value.rawFragment?.let { append('#').append(it) }
      }
    }
    val port = when {
      scheme == "http" && value.port == 80 -> -1
      scheme == "https" && value.port == 443 -> -1
      else -> value.port
    }
    return buildString {
      append(scheme).append("://")
      value.rawUserInfo?.let { append(it).append('@') }
      val normalizedHost = host.lowercase(Locale.ROOT)
      append(if (normalizedHost.contains(':')) "[$normalizedHost]" else normalizedHost)
      if (port >= 0) append(':').append(port)
      append(value.rawPath.orEmpty())
      value.rawQuery?.let { append('?').append(it) }
      value.rawFragment?.let { append('#').append(it) }
    }
  }
}