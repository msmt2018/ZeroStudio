package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiManagerLifecycleTest {
  @Test
  fun closeDisposesOwnedServicesInReverseOrderAndOnlyOnceByIdentity() {
    val events = ArrayList<String>()
    val first = TrackingService("first", events)
    val shared = TrackingService("shared", events)
    val last = TrackingService("last", events)
    val manager = manager(
      ownedServices = listOf(first, shared, shared, last),
      onDispose = { events += "manager" },
    )

    assertFalse(manager.isDisposed())
    manager.close()
    manager.close()

    assertTrue(manager.isDisposed())
    assertEquals(listOf("manager", "last", "shared", "first"), events)
    assertEquals(1, first.closeCount)
    assertEquals(1, shared.closeCount)
    assertEquals(1, last.closeCount)
    assertThrows(IllegalStateException::class.java) {
      manager.findFile("workspace://file")
    }
  }

  @Test
  fun borrowedServicesAreNotClosed() {
    val events = ArrayList<String>()
    val borrowed = TrackingService("borrowed", events)
    val manager = manager(
      ownedServices = emptyList(),
      onDispose = { events += "manager" },
    )

    manager.close()

    assertEquals(listOf("manager"), events)
    assertEquals(0, borrowed.closeCount)
  }

  @Test
  fun disposalAttemptsAllServicesAndSuppressesSecondaryFailures() {
    val events = ArrayList<String>()
    val first = TrackingService("first", events, IllegalArgumentException("first failure"))
    val second = TrackingService("second", events, IllegalStateException("second failure"))
    val manager = manager(
      ownedServices = listOf(first, second),
      onDispose = { events += "manager" },
    )

    val failure = assertThrows(IllegalStateException::class.java) { manager.close() }

    assertEquals("second failure", failure.message)
    assertEquals(1, failure.suppressed.size)
    assertEquals("first failure", failure.suppressed.single().message)
    assertEquals(listOf("manager", "second", "first"), events)
    assertTrue(manager.isDisposed())
    manager.close()
    assertEquals(1, first.closeCount)
    assertEquals(1, second.closeCount)
  }

  @Test
  fun managerHookFailureDoesNotSkipOwnedServiceCleanup() {
    val events = ArrayList<String>()
    val owned = TrackingService("owned", events)
    val manager = manager(
      ownedServices = listOf(owned),
      onDispose = {
        events += "manager"
        throw IllegalStateException("manager failure")
      },
    )

    val failure = assertThrows(IllegalStateException::class.java) { manager.close() }

    assertEquals("manager failure", failure.message)
    assertEquals(listOf("manager", "owned"), events)
    assertEquals(1, owned.closeCount)
  }

  private fun manager(
    ownedServices: List<AutoCloseable>,
    onDispose: () -> Unit,
  ): AbstractPsiManager = object : AbstractPsiManager(
    workspaceId = "lifecycle-workspace",
    fileSystem = serviceProxy(PsiFileSystem::class.java),
    documentManager = serviceProxy(PsiDocumentManager::class.java),
    referenceService = serviceProxy(PsiReferenceService::class.java),
    treeChangePublisher = serviceProxy(PsiTreeChangePublisher::class.java),
    elementFactory = serviceProxy(PsiElementFactory::class.java),
    fileFactory = serviceProxy(PsiFileFactory::class.java),
    parserFacade = serviceProxy(PsiParserFacade::class.java),
    ownedServices = ownedServices,
  ) {
    override fun onDispose() = onDispose.invoke()
  }

  @Suppress("UNCHECKED_CAST")
  private fun <T : Any> serviceProxy(type: Class<T>): T =
    Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
      when (method.returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Void.TYPE -> null
        else -> null
      }
    } as T

  private class TrackingService(
    private val id: String,
    private val events: MutableList<String>,
    private val failure: Throwable? = null,
  ) : AutoCloseable {
    var closeCount: Int = 0
      private set

    override fun close() {
      closeCount++
      events += id
      failure?.let { throw it }
    }
  }
}
