package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.internal.BoundedInputReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class DocumentIoCancellationMatrixTest {
  @Test fun cancelledReadPropagatesCancellation() {
    val cancelled = Job().apply { cancel() }
    assertThrows(CancellationException::class.java) {
      runBlocking(cancelled) {
        BoundedInputReader(ByteArrayInputStream(byteArrayOf(1, 2, 3))).readAll { _, _ -> }
      }
    }
  }
}