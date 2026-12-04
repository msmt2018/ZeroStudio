/*
 *  ZeroStudio IDE - Debugger Connection Layer
 *
 *  ConnectionBackedDebugger: 把 IDebugConnection(子项目 1 新抽象)
 *  适配到现有 com.zerostudio.debugger.api.Debugger(ide-debugger 老 API)。
 *
 *  用法:
 *    val conn = DebugConnectionRegistry.createForActive(target, settings)
 *    val adapter = ConnectionBackedDebugger(conn)
 *    adapter.run()  // 走 resolve -> connect -> attach 串成 flow,失败抛
 *    val debugger = adapter.debugger  // 之后用这个 Debugger 做 JDWP 操作
 *
 *  设计要点:
 *  - 不重复实现 JDWP 协议,只做"取 Socket -> 给 JdwpClient"的桥
 *  - 字节流由 JdwpClient 内部管,我们不碰
 *  - 5 种实现都通过 attachedSocket() 暴露 Socket(子项目 2~5 补齐 override)
 *  - 当前阶段 stub impl 的 attachedSocket() 抛 UnsupportedOperationException,
 *    所以调 run() 一定会失败,符合"先架构后实现"原则
 */

package com.zerostudio.idea.debugger.connection

import com.zerostudio.idea.utils.ILogger
import com.zerostudio.debugger.api.Debugger
import com.zerostudio.debugger.jdwp.JdwpClient

class ConnectionBackedDebugger(
    private val connection: IDebugConnection,
) {

    private val log = ILogger.ROOT

    /** 现有 JDWP Debugger 实例;run() 成功后才非 null */
    @Volatile
    var debugger: Debugger? = null
        private set

    /**
     * 走完 resolve -> connect -> attach,然后将 attachedTransport() 交给
     * JdwpClient,由唯一 reader/writer 接管 JDWP 会话。
     *
     * @return AttachInfo on success
     * @throws IllegalStateException 任何阶段失败 (state 会切到 Closed(error))
     */
    suspend fun run(): Result<AttachInfo> {
        // 1) resolve
        val resolveResult = connection.resolve()
        if (resolveResult.isFailure) {
            val error = resolveResult.exceptionOrNull()!!
            cleanupFailedAttach()
            return Result.failure(error)
        }

        // 2) connect
        val connectResult = connection.connect()
        if (connectResult.isFailure) {
            val error = connectResult.exceptionOrNull()!!
            cleanupFailedAttach()
            return Result.failure(error)
        }

        // 3) attach
        val attachResult = connection.attach()
        if (attachResult.isFailure) {
            val error = attachResult.exceptionOrNull()!!
            cleanupFailedAttach()
            return Result.failure(error)
        }
        val attachInfo = attachResult.getOrThrow()

        // 4) Transfer the already-negotiated byte stream to the JDWP engine.
        // attach() currently performs the single handshake + VM.Version probe;
        // the engine adopts the same stream without sending a second handshake.
        try {
            val transport = connection.attachedTransport()
            val client = JdwpClient()
            client.connectPreHandshaken(transport)
            debugger = Debugger.forClient(client)
            log.info("ConnectionBackedDebugger attached: ${connection.type} pid=${attachInfo.pid}")
        } catch (uoe: UnsupportedOperationException) {
            // Phase 12s: 失败路径必须 cleanup - 之前 return failure 不 cleanup,
            // connection 仍卡在 Attached state, FDs (LocalSocket / ServerSocket /
            // adb forward) 没人 release, 反复 attach 失败后 FDs 累积泄漏。
            // (跟 Phase 12p/12q/12r 同款问题)
            log.warn("ConnectionBackedDebugger: $uoe (this is expected for stub impls)")
            runCatching { connection.detach() }
            runCatching { connection.release() }
            return Result.failure(uoe)
        } catch (t: Throwable) {
            log.error("ConnectionBackedDebugger: bridging failed", t)
            runCatching { connection.detach() }
            runCatching { connection.release() }
            return Result.failure(t)
        }

        return Result.success(attachInfo)
    }

    private suspend fun cleanupFailedAttach() {
        runCatching { connection.detach() }
        runCatching { connection.release() }
    }

    /**
     * 释放: detach + release 连接,然后置空 debugger。
     */
    suspend fun shutdown() {
        try {
            connection.detach()
        } catch (t: Throwable) {
            log.warn("detach failed: ${t.message}")
        } finally {
            try {
                debugger?.disconnect()
            } catch (ignored: Throwable) {}
            debugger = null
            connection.release()
        }
    }
}
