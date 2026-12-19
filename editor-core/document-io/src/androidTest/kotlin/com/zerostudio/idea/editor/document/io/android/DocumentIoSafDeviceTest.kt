package com.zerostudio.idea.editor.document.io.android

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.editor.api.document.DocumentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentIoSafDeviceTest {
  @Test fun contentUriMappingAndProviderRoutingContract() {
    val uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Fsample.txt")
    val source = AndroidUriDocumentSourceMapper.toDocumentSource(uri)
    assertEquals(uri.toString(), source.uri.toString())
    assertEquals(uri, AndroidUriDocumentSourceMapper.toAndroidUri(source))
    val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
    val provider = AndroidSafDocumentProvider(context.contentResolver)
    assertTrue(provider.supports(source))
  }
}