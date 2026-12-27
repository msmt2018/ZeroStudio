package com.zerostudio.idea.terminal.runtime.pty

import com.zerostudio.idea.terminal.runtime.api.PtyEvent
import com.zerostudio.idea.terminal.runtime.api.PtySize
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.session.RuntimePtySessionProcess
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionProcessEvent
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionSupervisor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns only client-side PTY attachments and output sequencing. The supervisor
 * remains the sole owner of the Linux process, backend resources and Rootfs lease.
 */
class RuntimePtyControllerImpl(
    private val supervisor: RuntimeSessionSupervisor,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : RuntimePtyController, Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val sessions = ConcurrentHashMap<String, PtyChannel>()
    private val closed = AtomicBoolean(false)

    init {
        supervisor.bindPtyController(this)
    }

    override suspend fun create(sessionId: RuntimeSessionId, size: PtySize): RuntimePtyHandle {
        check(!closed.get()) { "PTY controller is closed" }
        val process = supervisor.requirePtyProcess(sessionId)
        process.resize(size.rows, size.columns, size.pixelWidth, size.pixelHeight)
        return attach(sessionId, 0L)
    }

    override suspend fun attach(
        sessionId: RuntimeSessionId,
        lastOutputSequence: Long,
    ): RuntimePtyHandle {
        check(!closed.get()) { "PTY controller is closed" }
        require(lastOutputSequence >= 0L)
        val process = supervisor.requirePtyProcess(sessionId)
        val channel = sessions.compute(sessionId.value) { _, current ->
            if (current != null && current.process === process) current
            else PtyChannel(sessionId, process).also(::startCollector)
        } ?: throw IllegalStateException("Unable to allocate PTY event channel")
        return ClientHandle(sessionId, channel, this).also { it.attach(lastOutputSequence) }
    }

    override suspend fun close(sessionId: RuntimeSessionId) {
        sessions.remove(sessionId.value)?.close()
        supervisor.cancelFromPtyController(sessionId)
    }

    private fun startCollector(channel: PtyChannel) {
        channel.collector = scope.launch {
            try {
                channel.process.events.collect { event ->
                    when (event) {
                        is RuntimeSessionProcessEvent.Output -> channel.publishOutput(event.bytes)
                        is RuntimeSessionProcessEvent.Error -> channel.publishError(event.message)
                        is RuntimeSessionProcessEvent.Exited -> channel.publishClosed(event.exitCode)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                channel.publishError(error.message ?: "PTY event collection failed")
            }
        }
    }

    private suspend fun detach(handle: ClientHandle) {
        handle.detachInternal()
        handle.channel.remove(handle)
    }

    private suspend fun attach(handle: ClientHandle, lastOutputSequence: Long) {
        handle.channel.add(handle, lastOutputSequence)
    }

    private fun removeChannelIfUnused(channel: PtyChannel) {
        // Keep the bounded output ring and its single collector alive while the
        // Linux session exists, even when no UI client is currently attached.
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        sessions.values.forEach { it.close() }
        sessions.clear()
        scope.cancel()
    }

    private inner class ClientHandle(
        override val sessionId: RuntimeSessionId,
        internal val channel: PtyChannel,
        private val owner: RuntimePtyControllerImpl,
    ) : RuntimePtyHandle {
        private val attached = AtomicBoolean(false)
        private val eventBus = MutableSharedFlow<PtyEvent>(replay = CLIENT_EVENT_BUFFER)
        override val events: Flow<PtyEvent> = eventBus.asSharedFlow()

        override suspend fun attach(lastOutputSequence: Long) {
            require(lastOutputSequence >= 0L)
            if (attached.compareAndSet(false, true)) {
                try {
                    owner.attach(this, lastOutputSequence)
                } catch (error: Throwable) {
                    attached.set(false)
                    throw error
                }
            } else {
                channel.replayTo(this, lastOutputSequence)
            }
        }

        override suspend fun detach() {
            owner.detach(this)
        }

        internal suspend fun detachInternal() {
            attached.set(false)
        }

        internal fun deliver(event: PtyEvent) {
            if (!attached.get()) return
            if (!eventBus.tryEmit(event)) {
                eventBus.tryEmit(PtyEvent.Error("PTY_CLIENT_BACKPRESSURE", "PTY event consumer is not keeping up"))
            }
        }

        override suspend fun write(bytes: ByteArray) {
            require(bytes.size <= MAX_INPUT_BYTES) { "PTY input exceeds $MAX_INPUT_BYTES bytes" }
            check(attached.get()) { "PTY handle is detached" }
            channel.process.write(bytes.copyOf())
        }

        override suspend fun resize(size: PtySize) {
            check(attached.get()) { "PTY handle is detached" }
            channel.process.resize(size.rows, size.columns, size.pixelWidth, size.pixelHeight)
        }

        override suspend fun signal(signal: RuntimeSignal) {
            check(attached.get()) { "PTY handle is detached" }
            channel.process.signal(signal)
        }

        override suspend fun close() = detach()
    }

    private inner class PtyChannel(
        val sessionId: RuntimeSessionId,
        val process: RuntimePtySessionProcess,
    ) {
        private val lock = Any()
        private val clients = LinkedHashSet<ClientHandle>()
        private val history = ArrayDeque<SequencedOutput>()
        private var retainedBytes = 0
        private var nextSequence = 1L
        private var exitStatus: Int? = null
        private var isClosed = false
        @Volatile var collector: Job? = null

        fun add(client: ClientHandle, lastSequence: Long) {
            synchronized(lock) {
                check(!isClosed) { "PTY session is closed" }
                clients.add(client)
                replayLocked(client, lastSequence)
            }
        }

        fun replayTo(client: ClientHandle, lastSequence: Long) {
            synchronized(lock) { replayLocked(client, lastSequence) }
        }

        private fun replayLocked(client: ClientHandle, lastSequence: Long) {
            val first = history.firstOrNull()?.sequence ?: nextSequence
            if (lastSequence + 1L < first) {
                client.deliver(PtyEvent.OutputGap(first))
            }
            history.asSequence()
                .filter { it.sequence > lastSequence }
                .forEach { frame ->
                    client.deliver(PtyEvent.Output(frame.sequence, frame.bytes.copyOf()))
                }
            if (isClosed) client.deliver(PtyEvent.Closed(exitStatus))
        }

        fun remove(client: ClientHandle) {
            synchronized(lock) { clients.remove(client) }
            this@RuntimePtyControllerImpl.removeChannelIfUnused(this)
        }

        fun publishOutput(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            synchronized(lock) {
                if (isClosed) return
                val frame = SequencedOutput(nextSequence++, bytes.copyOf())
                history.addLast(frame)
                retainedBytes += frame.bytes.size
                while (history.size > MAX_RETAINED_FRAMES || retainedBytes > MAX_RETAINED_BYTES) {
                    val removed = history.removeFirst()
                    retainedBytes -= removed.bytes.size
                }
                val event = PtyEvent.Output(frame.sequence, frame.bytes.copyOf())
                clients.toList().forEach { it.deliver(event) }
            }
        }

        fun publishError(message: String) {
            synchronized(lock) {
                if (!isClosed) clients.toList().forEach {
                    it.deliver(PtyEvent.Error("PTY_PROCESS_ERROR", message))
                }
            }
        }

        fun publishClosed(exitCode: Int) {
            synchronized(lock) {
                if (isClosed) return
                isClosed = true
                exitStatus = exitCode
                clients.toList().forEach { it.deliver(PtyEvent.Closed(exitCode)) }
            }
        }

        fun close() {
            synchronized(lock) {
                isClosed = true
                clients.toList().forEach { it.deliver(PtyEvent.Closed(exitStatus)) }
                clients.clear()
            }
            collector?.cancel()
        }
    }

    private data class SequencedOutput(val sequence: Long, val bytes: ByteArray)

    private companion object {
        const val MAX_INPUT_BYTES = 64 * 1024
        const val CLIENT_EVENT_BUFFER = 256
        const val MAX_RETAINED_FRAMES = 512
        const val MAX_RETAINED_BYTES = 512 * 1024
    }
}
