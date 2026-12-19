package com.zerostudio.idea.editor.document.io.android

import android.net.Uri
import android.test.InstrumentationTestCase
import com.zerostudio.idea.editor.api.document.DocumentSource

class DocumentIoSafDeviceTest : InstrumentationTestCase() {
  fun testContentUriMappingAndProviderRoutingContract() {
    val uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Fsample.txt")
    val source = AndroidUriDocumentSourceMapper.toDocumentSource(uri)
    assertEquals(uri.toString(), source.uri.toString())
    assertEquals(uri, AndroidUriDocumentSourceMapper.toAndroidUri(source))
    val provider = AndroidSafDocumentProvider(instrumentation.targetContext.contentResolver)
    assertTrue(provider.supports(source))
  }
}