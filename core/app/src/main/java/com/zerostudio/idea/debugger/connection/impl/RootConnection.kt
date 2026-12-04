/*
 *  ZeroStudio IDE - Debugger Connection Layer
 *
 *  RootConnection: Root 方案 (子项目 4) 真实实现。
 *
 *  流程:
 *    1. resolve: 探测设备是否 root (exec `su -c 'id'`)
 *    2. connect: `su -c 'cmd activity' / host attach agent` 准备 JDWP
 *    3. attach:  走 `su` 拉一个 root 进程直接读 /proc/<host_pid>/fd/<jdwp_socket>
 *               (host runtime 配合) 或 attach-agent
 *
 *  跟 AIDL / Shizuku 的关键区别: 走 root 权限直接 attach host JDWP socket,
 *  不需要 host app 主动 reverse-connect, 也不需要 Shizuku 服务。
 *
 *  当前实现策略 (子项目 4 骨架, 等子项目 8 host runtime 完成):
 *    - resolve: 跑 `su -c 'id'` 探测 root
 *    - connect: 标记 connect 成功 (具体 attach agent 命令由子项目 8 一起提供)
 *    - attach: 通过 RootClient (新文件) 走 su exec 拿 socket
 */

package com.zerostudio.idea.debugger.connection.impl

import com.zerostudio.idea.debugger.connection.AttachInfo
import com.zerostudio.idea.debugger.connection.BaseDebugConnection
import com.zerostudio.idea.debugger.connection.ConnectionCapability
import com.zerostudio.idea.debugger.connection.ConnectionError
import com.zerostudio.idea.debugger.connection.ConnectionRetryPolicy
import com.zerostudio.idea.debugger.connection.ConnectionState
import com.zerostudio.idea.debugger.connection.ConnectionType
import com.zerostudio.idea.debugger.connection.DebugConnectionSettings
import com.zerostudio.idea.debugger.connection.DebugTarget
import com.zerostudio.idea.debugger.connection.ResolveInfo
import com.zerostudio.debugger.jdwp.JdwpTransport
import com.zerostudio.idea.debugger.connection.aidl.AidlJdwpProtocol
import com.zerostudio.idea.debugger.connection.root.RootClient
import com.zerostudio.idea.debugger.connection.root.RootProbe
import com.zerostudio.idea.utils.ILogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

class RootConnection(
    target: DebugTarget,
    val settings: DebugConnectionSettings,
    private val rootProbe: RootProbe? = null,
    private val rootClient: RootClient? = null,
    private val retryPolicy: ConnectionRetryPolicy = ConnectionRetryPolicy(
        maxAttempts = settings.retryMaxAttempts,
        initialDelayMs = settings.retryInitialDelayMs,
    ),
) : BaseDebugConnection(ConnectionType.Root, target) {

    private val log = ILogger.ROOT

    override val capabilities: Set<ConnectionCapability> = setOf(
        ConnectionCapability.CanInstallInHost,   // root 可在 host 注入
        ConnectionCapability.CanReadProcNet,     // root 可读 /proc/<pid>/fd/
    )

    // ---- 注入解析 ----
    private val rootProbeImpl: RootProbe by lazy { rootProbe ?: RootProbe.create() }
    private val rootClientImpl: RootClient by lazy { rootClient ?: RootClient.create() }

    // ---- 运行时状态 ----
    // 子项目 4: Root 路径下走 InputStream/OutputStream (跟 AidlSocketConnection
    //   LocalBridge 路径同款), 不存 java.net.Socket 字段 (因 host jdwp 是
    //   abstract unix socket, 通过 su -c socat 转 stdin/stdout)
    @Volatile private var stream: com.zerostudio.idea.debugger.connection.root.RootJdwpStream? = null
    @Volatile private var input: java.io.InputStream? = null
    @Volatile private var output: java.io.OutputStream? = null
    @Volatile private var hostPid: Int = 0
    private val sessionIdGenerator = AtomicLong(System.currentTimeMillis())
    private val incoming = MutableSharedFlow<ByteArray>(replay = 0, extraBufferCapacity = 64)

    // ---- resolve: 探测 root ----

    override suspend fun resolve(): Result<ResolveInfo> {
        val attempt = retryPolicy.retry { _ ->
            runCatching {
                val ok = rootProbeImpl.probeHasRoot(settings.root.suBinPath)
                if (!ok) {
                    throw IOException("root not available (su=${settings.root.suBinPath} not granted)")
                }
            }.onFailure { log.debug("resolve attempt failed: {}", it.message) }
        }
        return if (attempt.isSuccess) {
            transitionTo(ConnectionState.Connecting)
            Result.success(
                ResolveInfo(
                    transportKind = "jdwp",
                    endpoint = "root:jdwp",
                    requiresHostRunning = false,
                )
            )
        } else {
            val t = attempt.exceptionOrNull()!!
            transitionTo(ConnectionState.Closed(mapResolveError(t)))
            Result.failure(t)
        }
    }

    // ---- connect: 找 host pid + 准备 attach ----

    override suspend fun connect(): Result<Unit> {
        val attempt = retryPolicy.retry { _ ->
            runCatching {
                val pid = rootClientImpl.findProcessId(
                    packageName = target.packageName,
                    suBin = settings.root.suBinPath,
                    timeoutMs = settings.root.probeTimeoutMs,
                )
                if (pid <= 0) {
                    throw IOException("could not find pid for ${target.packageName}")
                }
                hostPid = pid
                log.info("RootConnection: host pid = {}", pid)
            }.onFailure { log.warn("connect attempt failed: {}", it.message) }
        }
        return attempt.onSuccess {
            transitionTo(ConnectionState.Handshaking)
        }.onFailure { t ->
            transitionTo(ConnectionState.Closed(mapConnectError(t)))
        }
    }

    // ---- attach: 走 su + socat 拿 host JDWP stdin/stdout ----

    override suspend fun attach(): Result<AttachInfo> {
        val pid = hostPid
        if (pid <= 0) {
            return Result.failure(IllegalStateException("attach() before connect()"))
        }
        val attempt = retryPolicy.retry { _ ->
            runCatching {
                val s = rootClientImpl.openJdwpStream(
                    hostPid = pid,
                    suBin = settings.root.suBinPath,
                    timeoutMs = settings.root.probeTimeoutMs,
                )
                // Phase 17: 跟 InnetVmSocksConnection / AdbForwardConnection 同款
                //   try-catch close 模式 (Phase 12t), 之前 [performHandshakeAndVersionProbe]
                //   抛异常时 `s` (LiveProcess) 没人关, socat 子进程永远 leak。
                //   多次 retry 失败后子进程累积, 设备里跑一堆僵尸 socat, 占用内存 +
                //   占用 JDWP unix abstract namespace。
                try {
                    // 走 JDWP 握手 + VM.Version
                    val info = AidlJdwpProtocol.performHandshakeAndVersionProbe(
                        output = s.output,
                        input = s.input,
                        commandId = (sessionIdGenerator.incrementAndGet() and 0x7fffffff).toInt(),
                    )
                    stream = s
                    input = s.input
                    output = s.output
                    AttachInfo(
                        pid = pid,
                        jdwpSessionId = sessionIdGenerator.get(),
                        jdwpDescription = "${info.description} (${info.vmName} ${info.vmVersion}, jdwp ${info.jdwpVersion})",
                    )
                } catch (t: Throwable) {
                    runCatching { s.close() }
                    // Phase 17: 失败路径 input / output 也不要留半截引用, detach / release
                    //   拿空引用不做事。
                    input = null
                    output = null
                    throw t
                }
            }.onFailure { log.warn("attach attempt failed: {}", it.message) }
        }
        // 失败: 走 mapAttachError
        attempt.exceptionOrNull()?.let { t ->
            transitionTo(ConnectionState.Closed(mapAttachError(t)))
            return Result.failure(t)
        }
        // 成功但 post-condition 失败: 走 finishAttach (ok=false 分支)
        val info = attempt.getOrNull()!!
        val ins = input
        return finishAttach(
            info = info,
            ok = stream != null && ins != null && output != null,
            failureMsg = "attach returned but root jdwp stream is missing",
            // The JDWP engine takes exclusive ownership of this stream.
            onAttached = { /* no connection-layer reader */ },
        )
    }

    // ---- detach / 字节流 / 钩子 / 释放 ----

    override suspend fun detach() {
        val s = stream
        stream = null
        if (s != null) {
            runCatching {
                val out = output ?: s.output
                val cmd = AidlJdwpProtocol.buildVmDisposeCommand(0)
                synchronized(out) {
                    out.write(cmd)
                    out.flush()
                }
            }.onFailure { log.debug("detach: VM.Dispose failed: {}", it.message) }
            runCatching { s.close() }
        }
        input = null
        output = null
        transitionTo(ConnectionState.Closed(null))
    }

    override suspend fun sendJdwp(bytes: ByteArray) {
        val out = output ?: error("not attached")
        check(currentState() is ConnectionState.Attached) {
            "sendJdwp requires Attached state, was ${currentState()}"
        }
        withContext(Dispatchers.IO) {
            synchronized(out) {
                out.write(bytes)
                out.flush()
            }
        }
    }

    override fun receiveJdwp(): Flow<ByteArray> = incoming.asSharedFlow()

    override fun attachedSocket(): Socket {
        throw UnsupportedOperationException(
            "RootConnection uses a process stream; call attachedTransport()"
        )
    }

    override fun attachedTransport(): JdwpTransport {
        val active = stream ?: error("not attached")
        return JdwpTransport.fromStreams(
            input = active.input,
            output = active.output,
            closeable = java.io.Closeable { active.close() },
        )
    }

    override fun release() {
        runCatching { stream?.close() }
        stream = null
        input = null
        output = null
        super.release()
    }

    // ---- 私有 ----

    private fun startReadLoopFromStream(ins: java.io.InputStream) {
        Thread({
            try {
                val buf = ByteArray(8192)
                while (currentState() is ConnectionState.Attached) {
                    val n = try { ins.read(buf) } catch (e: IOException) { -1 }
                    if (n <= 0) break
                    val chunk = ByteArray(n)
                    System.arraycopy(buf, 0, chunk, 0, n)
                    incoming.tryEmit(chunk)
                }
            } catch (t: Throwable) {
                log.debug("RootConnection: read loop ended: {}", t.message)
            }
        }, "RootConnection-read").apply { isDaemon = true; start() }
    }

    private fun mapResolveError(t: Throwable): ConnectionError {
        val msg = t.message.orEmpty()
        return when {
            msg.contains("root", ignoreCase = true) -> ConnectionError.PermissionDenied
            t is IOException -> ConnectionError.IoFailure(t)
            else -> ConnectionError.Unknown(t)
        }
    }

    /**
     * Phase 6: 跟 AdbForwardConnection.mapXxxError 同款细分模式.
     * RootConnection 走 RootClient (su -c), 4 类错误来源:
     *   - su binary 不可达 (ConnectException) -> NetworkUnreachable
     *   - su permission denied (Permission denied) -> PermissionDenied
     *   - socat not installed / sock not found -> IoFailure
     *   - JDWP handshake fail -> JdwpHandshakeFailed
     */
    private fun mapConnectError(t: Throwable): ConnectionError = when (t) {
        is java.net.ConnectException -> ConnectionError.NetworkUnreachable
        is java.net.NoRouteToHostException -> ConnectionError.NetworkUnreachable
        is java.net.SocketTimeoutException -> ConnectionError.Timeout
        is java.io.IOException -> ConnectionError.IoFailure(t)
        else -> ConnectionError.Unknown(t)
    }

    private fun mapAttachError(t: Throwable): ConnectionError {
        val msg = t.message.orEmpty()
        return when {
            // su 权限拒绝
            msg.contains("permission denied", ignoreCase = true) ||
                msg.contains("not allowed", ignoreCase = true) ->
                ConnectionError.PermissionDenied
            // socat 不可用 / @jdwp socket not found
            msg.contains("socat", ignoreCase = true) && msg.contains("not found", ignoreCase = true) ||
                msg.contains("no jdwp socket", ignoreCase = true) ->
                ConnectionError.IoFailure(t)
            // JDWP 14 字节握手失败 / EOF
            msg.contains("Bad handshake", ignoreCase = true) ||
                msg.contains("EOF during handshake", ignoreCase = true) ->
                ConnectionError.JdwpHandshakeFailed
            // 通用 timeout
            msg.contains("timeout", ignoreCase = true) -> ConnectionError.Timeout
            t is java.io.IOException -> ConnectionError.IoFailure(t)
            else -> ConnectionError.Unknown(t)
        }
    }
}
