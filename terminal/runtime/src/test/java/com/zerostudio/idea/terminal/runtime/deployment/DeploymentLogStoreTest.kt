package com.zerostudio.idea.terminal.runtime.deployment

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DeploymentLogStoreTest {
    private lateinit var filesDirectory: File
    private lateinit var store: DeploymentLogStore

    @Before
    fun setUp() {
        val application = RuntimeEnvironment.getApplication()
        filesDirectory = File(application.cacheDir, "deployment-log-store-test")
        filesDirectory.deleteRecursively()
        check(filesDirectory.mkdirs())
        val context = object : ContextWrapper(application) {
            override fun getFilesDir(): File = filesDirectory
        }
        store = DeploymentLogStore(context)
    }

    @Test
    fun persistsStructuredEventsAndRestoresDisplayLines() {
        val event = event(
            taskId = "task-a",
            sequence = 3L,
            timestamp = 1_700_000_000_000L,
            phase = DeploymentPhase.EXTRACTING_ROOTFS,
            level = DeploymentLogLevel.WARNING,
            message = "Archive contains ownership metadata",
        )

        store.append(event)

        assertEquals(listOf(event), store.read("task-a"))
        assertEquals(
            listOf("[EXTRACTING_ROOTFS] [WARNING] Archive contains ownership metadata"),
            store.readLines("task-a"),
        )
    }

    @Test
    fun retainsOnlyTheNewestTwoHundredEvents() {
        repeat(205) { index ->
            store.append(event(taskId = "task-a", sequence = index.toLong(), message = "line-$index"))
        }

        val events = store.read("task-a")
        assertEquals(200, events.size)
        assertEquals(5L, events.first().sequence)
        assertEquals(204L, events.last().sequence)
    }

    @Test
    fun preservesFullProotBootstrapFailureTail() {
        val detail = buildString {
            append("Rootfs bootstrap via proot failed (exit 1):\\n")
            repeat(12 * 1024) { index ->
                append("bootstrap-output-")
                append(index)
                append('\\n')
            }
            append("E: Unable to locate package ubuntu-keyring")
        }

        store.append(
            event(
                taskId = "task-bootstrap",
                sequence = 1L,
                phase = DeploymentPhase.FAILED,
                level = DeploymentLogLevel.ERROR,
                message = detail,
            ),
        )

        assertEquals(detail, store.read("task-bootstrap").single().message)
        assertEquals(
            "[FAILED] [ERROR] $detail",
            store.readLines("task-bootstrap").single(),
        )
    }

    @Test
    fun isolatesEventsByDeploymentTaskId() {
        store.append(event(taskId = "task-a", sequence = 1L, message = "first task"))
        store.append(event(taskId = "task-b", sequence = 1L, message = "second task"))

        assertEquals(listOf("first task"), store.read("task-a").map { it.message })
        assertEquals(listOf("second task"), store.read("task-b").map { it.message })
    }

    @Test
    fun recoversFromCorruptLogFileAndAcceptsNewEvents() {
        val directory = File(filesDirectory, "LinuxSystem/deployment")
        check(directory.exists() || directory.mkdirs())
        File(directory, "deployment-logs.json").writeText("{not-json")

        assertTrue(store.read("task-a").isEmpty())

        store.append(event(taskId = "task-a", sequence = 1L, message = "recovered"))
        assertEquals(listOf("recovered"), store.read("task-a").map { it.message })
    }

    private fun event(
        taskId: String,
        sequence: Long,
        timestamp: Long = 1_700_000_000_000L,
        phase: DeploymentPhase = DeploymentPhase.DOWNLOADING_ROOTFS,
        level: DeploymentLogLevel = DeploymentLogLevel.INFO,
        message: String,
    ) = DeploymentLogEvent(
        taskId = taskId,
        sequence = sequence,
        timestampEpochMillis = timestamp,
        phase = phase,
        level = level,
        message = message,
    )
}
