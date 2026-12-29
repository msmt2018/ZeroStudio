package com.zerostudio.idea.terminal.runtime.session

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import com.zerostudio.idea.terminal.runtime.rootfs.RuntimeRootfsCatalog
import com.zerostudio.idea.terminal.runtime.rootfs.RuntimeRootfsLeaseProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class RuntimeSessionSupervisorTest {
    @Test
    fun successfulSessionRetainsLeaseUntilProcessExitAndPtyClose() = runTest {
        val fixture = Fixture(testScheduler)
        val handle = fixture.supervisor.create(fixture.request())
        assertEquals(TerminalSessionPhase.RUNNING, fixture.supervisor.inspect(handle.sessionId)?.phase)
        assertEquals(0, fixture.leases.closedCount)

        handle.cancel()
        advanceUntilIdle()

        assertEquals(1, fixture.leases.closedCount)
        assertTrue(fixture.factory.processes.single().closed)
        assertEquals(TerminalSessionPhase.TERMINATED, fixture.supervisor.inspect(handle.sessionId)?.phase)
        fixture.supervisor.close()
        runCurrent()
    }

    @Test
    fun closeAndJoinWaitsForProcessExitAndRootfsLeaseRelease() = runTest {
        val fixture = Fixture(testScheduler)
        fixture.supervisor.create(fixture.request())
        val process = fixture.factory.processes.single()
        process.autoExitOnTerminate = false

        val shutdown = async { fixture.supervisor.closeAndJoin() }
        runCurrent()
        advanceTimeBy(2_001L)
        runCurrent()

        assertFalse(shutdown.isCompleted)
        assertEquals(0, fixture.leases.closedCount)
        assertFalse(process.closed)

        process.confirmExit(-9)
        advanceUntilIdle()

        assertTrue(shutdown.isCompleted)
        assertEquals(1, fixture.leases.closedCount)
        assertTrue(process.closed)
    }

    @Test
    fun activeProcessQueryIgnoresTerminalHistoryAfterCleanup() = runTest {
        val fixture = Fixture(testScheduler)
        assertFalse(fixture.supervisor.hasActiveProcesses())

        val handle = fixture.supervisor.create(fixture.request())
        assertTrue(fixture.supervisor.hasActiveProcesses())

        handle.cancel()
        advanceUntilIdle()

        assertFalse(fixture.supervisor.hasActiveProcesses())
        assertEquals(TerminalSessionPhase.TERMINATED, fixture.store.get(handle.sessionId)?.phase)
        fixture.supervisor.close()
        runCurrent()
    }

    @Test
    fun factoryFailureReleasesLeaseAndPersistsFailedSession() = runTest {
        val fixture = Fixture(testScheduler)
        fixture.factory.launchFailure = IllegalStateException("backend unavailable")

        var failed = false
        try {
            fixture.supervisor.create(fixture.request())
        } catch (_: IllegalStateException) {
            failed = true
        }

        assertTrue(failed)
        assertEquals(1, fixture.leases.closedCount)
        val record = fixture.store.list().single()
        assertEquals(TerminalSessionPhase.FAILED, record.phase)
        assertEquals("SESSION_START_FAILED", record.errorCode)
        fixture.supervisor.close()
        runCurrent()
    }

    @Test
    fun cancelledStartupReleasesLeaseWhenNoProcessWasCreated() = runTest {
        val fixture = Fixture(testScheduler)
        fixture.factory.blockLaunch = true
        val creation = async { fixture.supervisor.create(fixture.request()) }
        runCurrent()
        creation.cancel()
        runCurrent()

        assertTrue(creation.isCancelled)
        assertEquals(1, fixture.leases.closedCount)
        assertEquals(TerminalSessionPhase.FAILED, fixture.store.list().single().phase)
        fixture.supervisor.close()
        runCurrent()
    }

    @Test
    fun failedPtyReattachTerminatesVerifiedOrphanBeforeReleasingLease() = runTest {
        val fixture = Fixture(testScheduler)
        val processId = Files.readSymbolicLink(Paths.get("/proc/self")).toString().toInt()
        val identity = LinuxProcessIdentityReader.read(processId)
        assertNotNull(identity)
        val actual = requireNotNull(identity)
        fixture.store.put(
            RuntimeSessionRecord(
                sessionId = "restored-session",
                rootfsId = "ubuntu-noble-arm64",
                purpose = RuntimeSessionPurpose.INTERACTIVE,
                lifecycle = RuntimeLifecyclePolicy.ServiceOwned,
                phase = TerminalSessionPhase.RUNNING,
                backendId = "proot",
                processId = actual.processId,
                processGroupId = actual.processGroupId,
                processStartTimeTicks = actual.startTimeTicks,
                clientId = "supervisor-test",
                createdAtEpochMillis = 1_000L,
                updatedAtEpochMillis = 1_000L,
                revision = 1L,
            ),
        )

        var restoreFailed = false
        try {
            fixture.supervisor.restore(
                RuntimeSessionId("restored-session"),
                RuntimeClientId("supervisor-test"),
            )
        } catch (_: IllegalStateException) {
            restoreFailed = true
        }
        assertTrue(restoreFailed)

        val finalRecord = fixture.store.get(RuntimeSessionId("restored-session"))
        assertEquals(TerminalSessionPhase.TERMINATED, finalRecord?.phase)
        assertEquals("SESSION_REATTACH_FAILED", finalRecord?.errorCode)
        assertEquals(1, fixture.leases.closedCount)
        fixture.supervisor.close()
        runCurrent()
    }

    @Test
    fun executionTimeoutTerminatesProcessBeforeReleasingLease() = runTest {
        val fixture = Fixture(testScheduler)
        val request = fixture.request().copy(
            resourcePolicy = RuntimeResourcePolicy(maxExecutionDurationMillis = 10L),
        )
        val handle = fixture.supervisor.create(request)

        advanceTimeBy(11L)
        advanceUntilIdle()

        val snapshot = fixture.supervisor.inspect(handle.sessionId)
        assertNotNull(snapshot)
        assertEquals(TerminalSessionPhase.FAILED, snapshot?.phase)
        assertEquals("SESSION_TIMEOUT", snapshot?.errorCode)
        assertTrue(fixture.factory.processes.single().forceTerminated)
        assertTrue(fixture.factory.processes.single().closed)
        assertEquals(1, fixture.leases.closedCount)
        fixture.supervisor.close()
        runCurrent()
    }

    private class Fixture(
        scheduler: kotlinx.coroutines.test.TestCoroutineScheduler,
    ) {
        val leases = FakeLeaseProvider()
        val factory = FakeProcessFactory()
        val store = InMemoryRecordStore()
        private val rootfs = InstalledRootfs(
            rootfsId = "ubuntu-noble-arm64",
            distribution = "ubuntu",
            release = "noble",
            architecture = "arm64",
            absolutePath = "/tmp/zerostudio-rootfs",
            backendId = "proot",
            status = RootfsInstallStatus.INSTALLED,
            verified = true,
            installedAtEpochMillis = 1L,
        )
        val supervisor = RuntimeSessionSupervisor(
            rootfsRegistry = object : RuntimeRootfsCatalog {
                override fun findInstalled(rootfsId: String): InstalledRootfs? =
                    rootfs.takeIf { it.rootfsId == rootfsId }
            },
            rootfsLeaseManager = leases,
            recordStore = store,
            processFactory = factory,
            dispatcher = StandardTestDispatcher(scheduler),
            clock = { scheduler.currentTime + 1_000L },
        )

        fun request() = RuntimeSessionRequest(
            rootfsId = RootfsId(rootfs.rootfsId),
            purpose = RuntimeSessionPurpose.INTERACTIVE,
            lifecycle = RuntimeLifecyclePolicy.ServiceOwned,
            clientId = RuntimeClientId("supervisor-test"),
            sessionId = RuntimeSessionId("session-${store.list().size + 1}"),
        )
    }

    private class FakeLeaseProvider : RuntimeRootfsLeaseProvider {
        var closedCount = 0
            private set

        override fun acquireShared(rootfsId: String): Closeable = Closeable {
            closedCount += 1
        }
    }

    private class FakeProcessFactory : RuntimeSessionProcessFactory {
        val processes = ArrayList<FakeProcess>()
        var launchFailure: Throwable? = null
        var blockLaunch: Boolean = false

        override suspend fun launch(
            sessionId: RuntimeSessionId,
            request: RuntimeSessionRequest,
            rootfs: InstalledRootfs,
        ): RuntimeSessionProcess {
            launchFailure?.let { throw it }
            if (blockLaunch) awaitCancellation()
            return FakeProcess().also(processes::add)
        }

        override suspend fun attach(
            record: RuntimeSessionRecord,
            rootfs: InstalledRootfs,
        ): RuntimeSessionProcess? = null

        override suspend fun terminateOrphan(record: RuntimeSessionRecord): Boolean = true
    }

    private class FakeProcess : RuntimeSessionProcess {
        private val exit = CompletableDeferred<Int?>()
        override val identity = LinuxProcessIdentity(
            processId = 42,
            parentProcessId = 1,
            processGroupId = 42,
            startTimeTicks = 100L,
        )
        var gracefulTerminated = false
            private set
        var forceTerminated = false
            private set
        var closed = false
            private set
        var autoExitOnTerminate = true

        override suspend fun awaitExit(): Int? = exit.await()

        override suspend fun terminate(graceful: Boolean) {
            if (graceful) gracefulTerminated = true else forceTerminated = true
            if (autoExitOnTerminate) exit.complete(if (graceful) 0 else -9)
        }

        fun confirmExit(exitCode: Int) {
            exit.complete(exitCode)
        }

        override fun close() {
            closed = true
        }
    }

    private class InMemoryRecordStore : RuntimeSessionRecordStore {
        private val records = ConcurrentHashMap<String, RuntimeSessionRecord>()

        override fun get(sessionId: RuntimeSessionId): RuntimeSessionRecord? = records[sessionId.value]

        override fun list(): List<RuntimeSessionRecord> = records.values.toList()

        override fun put(record: RuntimeSessionRecord) {
            val previous = records[record.sessionId]
            require(previous == null || record.revision > previous.revision ||
                (record.revision == previous.revision && record == previous))
            records[record.sessionId] = record
        }

        override fun remove(sessionId: RuntimeSessionId): Boolean = records.remove(sessionId.value) != null
    }
}
