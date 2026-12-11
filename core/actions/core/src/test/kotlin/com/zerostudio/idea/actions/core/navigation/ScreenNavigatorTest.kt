package com.zerostudio.idea.actions.core.navigation

import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionProviderId
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenNavigatorTest {
  @Test
  fun navigateAppliesDefaultsAndPopUpdatesTheBackStack() = runBlocking {
    val home = destination("editor.home")
    val file = DestinationDefinition(
      id = DestinationId("editor.file"),
      providerId = providerId,
      kind = DestinationKind.COMPOSE_SCREEN,
      factoryKey = "editor.file",
      argumentSchema = listOf(
        DestinationArgumentSpec("uri", DestinationArgumentType.TEXT, required = true),
        DestinationArgumentSpec(
          "readOnly",
          DestinationArgumentType.FLAG,
          defaultValue = ActionValue.Flag(false),
        ),
      ),
    )
    val (registry, host, navigator) = setup(home, file)
    val missing = navigator.navigate(NavigationRequest(DestinationId("editor.missing")))
    assertTrue(missing is NavigationResult.DestinationMissing)

    val opened = navigator.navigate(
      NavigationRequest(
        DestinationId("editor.file"),
        DestinationArguments(mapOf("uri" to ActionValue.Text("file:///workspace/Main.kt"))),
      )
    ) as NavigationResult.Navigated

    assertEquals(ActionValue.Flag(false), opened.entry.arguments["readOnly"])
    assertEquals(1, navigator.snapshots.value.entries.size)
    assertEquals(opened.entry.id, host.active.single().id)

    val popped = navigator.pop()
    assertTrue(popped is NavigationResult.Popped)
    assertTrue(navigator.snapshots.value.entries.isEmpty())
    assertTrue(host.active.isEmpty())
  }

  @Test
  fun singleTopReusesTheCurrentEntry() = runBlocking {
    val (_, host, navigator) = setup(destination("editor.home"))
    val first = navigator.navigate(NavigationRequest(DestinationId("editor.home"))) as
      NavigationResult.Navigated
    val second = navigator.navigate(
      NavigationRequest(
        DestinationId("editor.home"),
        launchMode = NavigationLaunchMode.SINGLE_TOP,
      )
    ) as NavigationResult.Navigated

    assertTrue(second.reused)
    assertEquals(first.entry.id, second.entry.id)
    assertEquals(1, navigator.snapshots.value.entries.size)
    assertEquals(1, host.active.size)
  }

  @Test
  fun singleInstanceReusesExistingEntryAndPopsEntriesAboveIt() = runBlocking {
    val singleton = destination(
      "editor.singleton",
      instancePolicy = DestinationInstancePolicy.SINGLE_INSTANCE,
    )
    val normal = destination("editor.normal")
    val (_, host, navigator) = setup(singleton, normal)

    val first = navigator.navigate(NavigationRequest(singleton.id)) as NavigationResult.Navigated
    navigator.navigate(NavigationRequest(normal.id))
    val reused = navigator.navigate(NavigationRequest(singleton.id)) as NavigationResult.Navigated

    assertTrue(reused.reused)
    assertEquals(first.entry.id, reused.entry.id)
    assertEquals(listOf(singleton.id), navigator.snapshots.value.entries.map { it.destination.id })
    assertEquals(listOf(singleton.id), host.active.map { it.destination.id })
  }

  @Test
  fun replaceTopRollsBackWhenNewHostOpenIsRejected() = runBlocking {
    val first = destination("editor.first")
    val second = destination("editor.second")
    val (_, host, navigator) = setup(first, second)
    val original = navigator.navigate(NavigationRequest(first.id)) as NavigationResult.Navigated
    host.rejectOpenFor = second.id

    val result = navigator.navigate(
      NavigationRequest(second.id, launchMode = NavigationLaunchMode.REPLACE_TOP)
    )

    assertTrue(result is NavigationResult.HostRejected)
    assertEquals(listOf(original.entry.id), navigator.snapshots.value.entries.map { it.id })
    assertEquals(listOf(original.entry.id), host.active.map { it.id })
  }

  @Test
  fun popToRollsBackClosedEntriesWhenAHostRejectsOneClose() = runBlocking {
    val first = destination("editor.first")
    val second = destination("editor.second")
    val third = destination("editor.third")
    val (_, host, navigator) = setup(first, second, third)
    navigator.navigate(NavigationRequest(first.id))
    navigator.navigate(NavigationRequest(second.id))
    navigator.navigate(NavigationRequest(third.id))
    val originalStack = navigator.snapshots.value.entries.map { it.id }
    host.rejectCloseFor = second.id

    val result = navigator.popTo(first.id)

    assertTrue(result is NavigationResult.HostRejected)
    assertEquals(originalStack, navigator.snapshots.value.entries.map { it.id })
    assertEquals(originalStack, host.active.map { it.id })
  }

  @Test
  fun restoreRebuildsHostStateAndKeepsEntryIdsUnique() = runBlocking {
    val first = destination("editor.first")
    val second = destination("editor.second")
    val third = destination("editor.third")
    val (registry, host, originalNavigator) = setup(first, second, third)
    originalNavigator.navigate(NavigationRequest(first.id))
    originalNavigator.navigate(NavigationRequest(second.id))
    val saved = originalNavigator.snapshots.value
    val restoredNavigator = ScreenNavigator(hostId, registry, hostRegistry(host))

    val result = restoredNavigator.restore(saved)
    assertTrue(result is NavigationResult.Restored)
    val newEntry = restoredNavigator.navigate(NavigationRequest(third.id)) as
      NavigationResult.Navigated

    assertEquals(3, restoredNavigator.snapshots.value.entries.size)
    assertEquals(3, host.active.size)
    assertEquals(
      restoredNavigator.snapshots.value.entries.size,
      restoredNavigator.snapshots.value.entries.map { it.id }.distinct().size,
    )
    assertFalse(saved.entries.any { it.id == newEntry.entry.id })
  }

  @Test
  fun restoringAnEmptySnapshotClearsTheExistingHostStack() = runBlocking {
    val home = destination("editor.home")
    val (_, host, navigator) = setup(home)
    navigator.navigate(NavigationRequest(home.id))
    assertEquals(1, host.active.size)

    val empty = NavigationSnapshot(0L, hostId, emptyList())
    val result = navigator.restore(empty)

    assertTrue(result is NavigationResult.Restored)
    assertTrue(navigator.snapshots.value.entries.isEmpty())
    assertTrue(host.active.isEmpty())
  }

  @Test
  fun restoreRejectsDuplicateEntryIdsWithoutChangingHostState() = runBlocking {
    val home = destination("editor.home")
    val (registry, host, navigator) = setup(home)
    val opened = navigator.navigate(NavigationRequest(home.id)) as NavigationResult.Navigated
    val before = host.active.toList()
    val duplicate = NavigationSnapshot(
      version = 9L,
      hostId = hostId,
      entries = listOf(opened.entry, opened.entry),
    )
    val target = ScreenNavigator(hostId, registry, hostRegistry(host))

    val result = target.restore(duplicate)

    assertTrue(result is NavigationResult.RestoreRejected)
    assertEquals(before, host.active)
    assertTrue(target.snapshots.value.entries.isEmpty())
  }

  @Test
  fun restoreRejectsDestinationsThatForbidRestoration() = runBlocking {
    val neverRestore = destination(
      "editor.transient",
      restorePolicy = DestinationRestorePolicy.NEVER,
    )
    val (registry, host, navigator) = setup(neverRestore)
    val opened = navigator.navigate(NavigationRequest(neverRestore.id)) as
      NavigationResult.Navigated
    val saved = navigator.snapshots.value
    val secondNavigator = ScreenNavigator(hostId, registry, hostRegistry(host))

    val result = secondNavigator.restore(saved)

    assertTrue(result is NavigationResult.RestoreRejected)
    assertEquals(opened.entry.id, navigator.currentEntry?.id)
  }

  @Test
  fun backStackCapacityRejectsAdditionalEntriesAndOversizedRestore() = runBlocking {
    val first = destination("editor.first")
    val second = destination("editor.second")
    val (registry, host, normalNavigator) = setup(first, second)
    normalNavigator.navigate(NavigationRequest(first.id))
    normalNavigator.navigate(NavigationRequest(second.id))
    val saved = normalNavigator.snapshots.value
    val boundedNavigator = ScreenNavigator(
      hostId,
      registry,
      hostRegistry(host),
      maxBackStackEntries = 1,
    )

    val restore = boundedNavigator.restore(saved)
    assertTrue(restore is NavigationResult.BackStackLimitReached)

    val singleEntryNavigator = ScreenNavigator(
      hostId,
      registry,
      hostRegistry(host),
      maxBackStackEntries = 1,
    )
    val firstResult = singleEntryNavigator.navigate(NavigationRequest(first.id))
    val overflow = singleEntryNavigator.navigate(NavigationRequest(second.id))

    assertTrue(firstResult is NavigationResult.Navigated)
    assertTrue(overflow is NavigationResult.BackStackLimitReached)
    assertEquals(1, singleEntryNavigator.snapshots.value.entries.size)
  }

  @Test
  fun concurrentNavigationRequestsAreSerialized() = runBlocking {
    val first = destination("editor.first")
    val second = destination("editor.second")
    val (_, host, navigator) = setup(first, second)
    host.openDelayMillis = 10L

    coroutineScope {
      val firstRequest = async { navigator.navigate(NavigationRequest(first.id)) }
      val secondRequest = async { navigator.navigate(NavigationRequest(second.id)) }
      assertTrue(firstRequest.await() is NavigationResult.Navigated)
      assertTrue(secondRequest.await() is NavigationResult.Navigated)
    }

    assertEquals(2, navigator.snapshots.value.entries.size)
    assertEquals(2, host.active.size)
  }

  private fun setup(
    vararg definitions: DestinationDefinition,
  ): Triple<DestinationRegistry, FakeNavigationHost, ScreenNavigator> {
    val registry = DestinationRegistry()
    registry.registerAll(definitions.toList())
    val host = FakeNavigationHost(hostId)
    val hosts = NavigationHostRegistry()
    hosts.register(host)
    return Triple(registry, host, ScreenNavigator(hostId, registry, hosts))
  }

  private fun hostRegistry(host: FakeNavigationHost): NavigationHostRegistry =
    NavigationHostRegistry().also { it.register(host) }

  private fun destination(
    id: String,
    instancePolicy: DestinationInstancePolicy = DestinationInstancePolicy.MULTIPLE,
    restorePolicy: DestinationRestorePolicy = DestinationRestorePolicy.RESTORE,
  ) = DestinationDefinition(
    id = DestinationId(id),
    providerId = providerId,
    kind = DestinationKind.COMPOSE_SCREEN,
    factoryKey = id,
    instancePolicy = instancePolicy,
    restorePolicy = restorePolicy,
  )

  private class FakeNavigationHost(
    override val id: NavigationHostId,
  ) : NavigationHost {
    override val supportedKinds = DestinationKind.values().toSet()
    val active = ArrayList<ScreenEntry>()
    var rejectOpenFor: DestinationId? = null
    var rejectCloseFor: DestinationId? = null
    var openDelayMillis: Long = 0L

    override suspend fun open(entry: ScreenEntry): NavigationHostResult {
      if (openDelayMillis > 0) delay(openDelayMillis)
      if (entry.destination.id == rejectOpenFor) {
        return NavigationHostResult.Rejected("Open rejected")
      }
      active.removeAll { it.id == entry.id }
      active += entry
      return NavigationHostResult.Accepted
    }

    override suspend fun close(entry: ScreenEntry): NavigationHostResult {
      if (entry.destination.id == rejectCloseFor) {
        return NavigationHostResult.Rejected("Close rejected")
      }
      active.removeAll { it.id == entry.id }
      return NavigationHostResult.Accepted
    }

    override suspend fun restore(entries: List<ScreenEntry>): NavigationHostResult {
      active.clear()
      active.addAll(entries)
      return NavigationHostResult.Accepted
    }
  }

  private companion object {
    val hostId = NavigationHostId("main.window")
    val providerId = ActionProviderId("editor.navigation")
  }
}
