package com.zerostudio.idea.terminal.runtime.service

import android.os.Bundle
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessRequester
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessResult
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessStatus
import java.io.File
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RuntimeCommandIpcAdapterTest {
    @Test
    fun commandCancellationIsBoundToTheStartingBinderEndpoint() = runTest {
        val executor = FakeCommandExecutor()
        val adapter = RuntimeCommandIpcAdapter(executor, StandardTestDispatcher(testScheduler))
        val sentByOwner = CopyOnWriteArrayList<Message>()
        val sentByImpostor = CopyOnWriteArrayList<Message>()
        val ownerBinder = mock<IBinder>()
        val owner = messenger(ownerBinder, sentByOwner)
        val sameOwnerEndpoint = messenger(ownerBinder, CopyOnWriteArrayList())
        val impostor = messenger(mock<IBinder>(), sentByImpostor)

        adapter.handle(executeMessage(owner))
        runCurrent()
        val commandId = acceptedCommandId(sentByOwner)

        adapter.handle(cancelMessage(impostor, commandId))
        runCurrent()
        assertEquals(0, executor.cancelled.size)
        assertTrue(sentByImpostor.any { it.what == RuntimeIpcProtocol.MSG_ERROR })

        adapter.handle(cancelMessage(sameOwnerEndpoint, commandId))
        runCurrent()
        assertEquals(listOf(commandId), executor.cancelled)
        assertTrue(sentByOwner.isNotEmpty())

        adapter.closeAndJoin()
    }

    @Test
    fun chrootCommandRequiresExplicitConsentAndReceivesScopedAuthorization() = runTest {
        val executor = FakeCommandExecutor()
        var rootRequests = 0
        val provider = RuntimeBackendAuthorizationProvider(
            rootAccessRequester = RootAccessRequester { confirmed, _ ->
                rootRequests += 1
                assertTrue(confirmed)
                RootAccessResult(
                    status = RootAccessStatus.GRANTED,
                    suExecutable = File("/system/bin/su"),
                    effectiveUid = 0,
                    diagnostic = "granted",
                )
            },
        )
        val adapter = RuntimeCommandIpcAdapter(
            executor,
            StandardTestDispatcher(testScheduler),
            provider,
        )
        val sent = CopyOnWriteArrayList<Message>()
        val replyTo = messenger(mock<IBinder>(), sent)

        adapter.handle(executeMessage(replyTo).apply {
            data = Bundle(data).apply {
                putString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID, "chroot")
            }
        })
        runCurrent()

        assertEquals(0, rootRequests)
        assertTrue(sent.any { it.what == RuntimeIpcProtocol.MSG_ERROR })
        assertTrue(executor.executed.isEmpty())

        sent.clear()
        adapter.handle(executeMessage(replyTo).apply {
            data = Bundle(data).apply {
                putString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID, "chroot")
                putBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, true)
            }
        })
        runCurrent()

        assertEquals(1, rootRequests)
        assertEquals("chroot", executor.lastRequest?.backendId)
        assertTrue(!executor.lastRequest?.backendAuthorizationToken.isNullOrBlank())
        assertTrue(executor.lastRequest?.commandId != null)
        assertTrue(executor.lastRequest?.clientId != null)

        adapter.closeAndJoin()
        provider.close()
    }

    @Test
    fun outputChunksAreSentInSequenceBeforeTheTerminalResult() = runTest {
        val executor = FakeCommandExecutor()
        val adapter = RuntimeCommandIpcAdapter(executor, StandardTestDispatcher(testScheduler))
        val sent = CopyOnWriteArrayList<Message>()
        val replyTo = messenger(mock<IBinder>(), sent)

        adapter.handle(executeMessage(replyTo))
        runCurrent()
        val commandId = acceptedCommandId(sent)

        executor.output.send(output(commandId, 1L, byteArrayOf(1)))
        executor.output.send(output(commandId, 2L, byteArrayOf(2)))
        executor.output.close()
        executor.result.emit(
            RuntimeCommandResult(
                commandId = RuntimeCommandId(commandId),
                phase = RuntimeExecutionPhase.SUCCEEDED,
                exitStatus = 0,
                startedAtEpochMillis = 1L,
                completedAtEpochMillis = 2L,
                stdoutBytes = 2L,
                stderrBytes = 0L,
                outputTruncated = false,
            ),
        )
        runCurrent()

        val commandMessages = sent.filter {
            it.data?.getString(RuntimeIpcProtocol.KEY_COMMAND_ID) == commandId
        }
        val outputSequences = commandMessages
            .filter { it.what == RuntimeIpcProtocol.MSG_COMMAND_OUTPUT }
            .map { it.data.getLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE) }
        val resultIndex = commandMessages.indexOfFirst {
            it.what == RuntimeIpcProtocol.MSG_COMMAND_RESULT
        }
        val lastOutputIndex = commandMessages.indexOfLast {
            it.what == RuntimeIpcProtocol.MSG_COMMAND_OUTPUT
        }

        assertEquals(listOf(1L, 2L), outputSequences)
        assertTrue(resultIndex > lastOutputIndex)
        adapter.closeAndJoin()
    }

    @Test
    fun closeAndJoinCancelsACommandThatFinishesStartingAfterShutdownBegins() = runTest {
        val executor = FakeCommandExecutor()
        val executeGate = CompletableDeferred<Unit>()
        executor.executeGate = executeGate
        val adapter = RuntimeCommandIpcAdapter(executor, StandardTestDispatcher(testScheduler))
        val sent = CopyOnWriteArrayList<Message>()

        adapter.handle(executeMessage(messenger(mock<IBinder>(), sent)))
        runCurrent()
        executor.executeStarted.await()

        val closeJob = async { adapter.closeAndJoin() }
        runCurrent()
        assertFalse("Shutdown must wait for an in-flight command start", closeJob.isCompleted)

        executeGate.complete(Unit)
        closeJob.await()
        val startedCommandId = requireNotNull(executor.executed.single().commandId).value
        assertEquals(listOf(startedCommandId), executor.cancelled)
    }

    @Test
    fun closeAndJoinCancelsOwnedCommandsBeforeReturning() = runTest {
        val executor = FakeCommandExecutor()
        val adapter = RuntimeCommandIpcAdapter(executor, StandardTestDispatcher(testScheduler))
        val sent = CopyOnWriteArrayList<Message>()
        val replyTo = messenger(mock<IBinder>(), sent)

        adapter.handle(executeMessage(replyTo))
        runCurrent()
        val commandId = acceptedCommandId(sent)

        adapter.closeAndJoin()

        assertEquals(listOf(commandId), executor.cancelled)
        val rejected = CopyOnWriteArrayList<Message>()
        adapter.handle(executeMessage(messenger(mock<IBinder>(), rejected)))
        runCurrent()
        assertTrue(rejected.any { it.what == RuntimeIpcProtocol.MSG_ERROR })
    }

    private fun messenger(binder: IBinder, sent: MutableList<Message>): Messenger =
        mock<Messenger>().also { messenger ->
            whenever(messenger.binder).thenReturn(binder)
            doAnswer { invocation ->
                val message = invocation.getArgument<Message>(0)
                sent += Message.obtain(message)
                null
            }.whenever(messenger).send(any())
        }

    private fun executeMessage(replyTo: Messenger): Message =
        Message.obtain(null, RuntimeIpcProtocol.MSG_EXECUTE_COMMAND).apply {
            this.replyTo = replyTo
            data = Bundle().apply {
                putString(RuntimeIpcProtocol.KEY_REQUEST_ID, "request-1")
                putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, ROOTFS_ID)
                putString(RuntimeIpcProtocol.KEY_EXECUTABLE, "/bin/echo")
                putStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS, arrayListOf("hello"))
                putStringArrayList(RuntimeIpcProtocol.KEY_ENVIRONMENT, arrayListOf("PATH=/bin"))
                putBoolean(RuntimeIpcProtocol.KEY_ENVIRONMENT_INHERIT, false)
                putString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY, "/")
                putInt(RuntimeIpcProtocol.KEY_MAX_CONCURRENT_PROCESSES, 1)
                putLong(RuntimeIpcProtocol.KEY_MAX_OUTPUT_BYTES, 4096L)
                putLong(RuntimeIpcProtocol.KEY_MAX_EXECUTION_DURATION_MILLIS, 10_000L)
                putBoolean(RuntimeIpcProtocol.KEY_KILL_PROCESS_TREE, true)
            }
        }

    private fun cancelMessage(replyTo: Messenger, commandId: String): Message =
        Message.obtain(null, RuntimeIpcProtocol.MSG_CANCEL_COMMAND).apply {
            this.replyTo = replyTo
            data = Bundle().apply {
                putString(RuntimeIpcProtocol.KEY_REQUEST_ID, "cancel-$commandId")
                putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandId)
            }
        }

    private fun acceptedCommandId(messages: List<Message>): String =
        messages.first { it.what == RuntimeIpcProtocol.MSG_RESULT }
            .data.getString(RuntimeIpcProtocol.KEY_COMMAND_ID)
            ?: error("Command acceptance response did not contain command_id")

    private fun output(commandId: String, sequence: Long, bytes: ByteArray) =
        RuntimeOutputEvent(
            commandId = RuntimeCommandId(commandId),
            sequence = sequence,
            stream = RuntimeOutputStream.STDOUT,
            bytes = bytes,
            timestampEpochMillis = sequence,
        )

    private class FakeCommandExecutor : RuntimeCommandExecutor {
        val output = Channel<RuntimeOutputEvent>(Channel.UNLIMITED)
        val result = MutableSharedFlow<RuntimeCommandResult>(replay = 1)
        val cancelled = CopyOnWriteArrayList<String>()
        val executed = CopyOnWriteArrayList<RuntimeCommandRequest>()
        val executeStarted = CompletableDeferred<Unit>()
        var executeGate: CompletableDeferred<Unit>? = null
        val lastRequest: RuntimeCommandRequest?
            get() = executed.lastOrNull()

        override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
            executed += request
            executeStarted.complete(Unit)
            executeGate?.let { gate -> withContext(NonCancellable) { gate.await() } }
            val commandId = request.commandId ?: RuntimeCommandId("command-1")
            return object : RuntimeCommandHandle {
                override val commandId: RuntimeCommandId = commandId
                override val output: Flow<RuntimeOutputEvent> = this@FakeCommandExecutor.output.receiveAsFlow()
                override val result: Flow<RuntimeCommandResult> = this@FakeCommandExecutor.result
                override suspend fun cancel() {
                    this@FakeCommandExecutor.cancel(commandId)
                }
            }
        }

        override suspend fun cancel(commandId: RuntimeCommandId) {
            cancelled += commandId.value
            output.close()
            result.tryEmit(
                RuntimeCommandResult(
                    commandId = commandId,
                    phase = RuntimeExecutionPhase.CANCELLED,
                    exitStatus = null,
                    startedAtEpochMillis = 1L,
                    completedAtEpochMillis = 2L,
                    stdoutBytes = 0L,
                    stderrBytes = 0L,
                    outputTruncated = false,
                ),
            )
        }

        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> =
            output.receiveAsFlow()

        override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> = result
    }

    private companion object {
        const val ROOTFS_ID = "ubuntu-noble-arm64"
    }
}
