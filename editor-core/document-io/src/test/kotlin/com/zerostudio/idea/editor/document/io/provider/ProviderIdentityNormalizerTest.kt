package com.zerostudio.idea.editor.document.io.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.net.URI

class ProviderIdentityNormalizerTest {
  @Test fun normalizesSchemeHostAndDefaultPort() {
    assertEquals(
      "https://example.com/a",
      ProviderIdentityNormalizer.normalize(URI("HTTPS://Example.COM:443/a")),
    )
  }

  @Test fun preservesPathCaseAndQueryIdentity() {
    val upper = ProviderIdentityNormalizer.normalize(URI("https://example.com/File?token=A"))
    val lower = ProviderIdentityNormalizer.normalize(URI("https://example.com/file?token=A"))
    val otherToken = ProviderIdentityNormalizer.normalize(URI("https://example.com/File?token=B"))
    assertNotEquals(upper, lower)
    assertNotEquals(upper, otherToken)
  }
}