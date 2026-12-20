package com.zerostudio.idea.editor.document.io.internal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IoOperationScopeTest {
  @Test fun closeCancelsOwnedOperationJob() = runBlocking {
    val scope = IoOperationScope(coroutineContext)
    assertTrue(scope.isActive)
    scope.close()
    assertFalse(scope.isActive)
  }

  @Test fun childJobIsCancelledWithOperation() = runBlocking {
    val parent = Job()
    val scope = IoOperationScope(parent)
    scope.cancel(CancellationException("test"))
    assertFalse(scope.isActive)
    parent.cancel()
  }
}