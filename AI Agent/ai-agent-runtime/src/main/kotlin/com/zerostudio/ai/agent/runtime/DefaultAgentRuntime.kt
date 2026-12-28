package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.*
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.runtime.ChatGenerationOptions
import com.zerostudio.ai.chat.runtime.ChatToolChoice
import com.zerostudio.ai.chat.runtime.ChatToolDefinition
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.chat.runtime.ChatModelRequest
import com.zerostudio.ai.chat.runtime.ChatModelContext
import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentHashMap

/**
 * Executes bounded model/tool turns. All side effects pass through the permission gate;
 * tool adapters never receive raw provider credentials or direct UI state.
 */
class DefaultAgentRuntime(
    parentScope: CoroutineScope,
    private val gateway: ChatModelGateway,
    private val tools: AgentToolRegistry,
    private val permissions: AgentPermissionGate,
    private val store: AgentRunStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val defaultApprovalTimeoutMillis: Long = 5 * 60 * 1_000L
) : AgentRuntime, AutoCloseable {
    private val runtimeJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + runtimeJob)
    private val jobs = ConcurrentHashMap<AgentRunId, Job>()
    private val approvals = ConcurrentHashMap<String, ApprovalWaiter>()
    private val controls = ConcurrentHashMap<AgentRunId, RunControl>()
    private val stateMutex = Mutex()
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    override suspend fun start(request: AgentRunRequest): AgentRunSnapshot {
        check(!closed.get()) { "Agent runtime is closed" }
        val runId = AgentRunId(UUID.randomUUID().toString())
        val now = clock()
        val snapshot = AgentRunSnapshot(
            runId = runId,
            agentId = request.agentId,
            workspaceId = request.workspaceId,
            status = AgentRunStatus.CREATED,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            sequence = 0
        )
        store.create(snapshot)
        controls[runId] = RunControl()
        emit(runId, AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED))
        val job = scope.launch { execute(runId, request) }
        jobs[runId] = job
        job.invokeOnCompletion { jobs.remove(runId, job) }
        return store.get(runId) ?: snapshot
    }

    override fun observe(runId: AgentRunId): Flow<AgentEventEnvelope> = store.observe(runId)

    override suspend fun snapshot(runId: AgentRunId): AgentRunSnapshot? = store.get(runId)

    override suspend fun cancel(runId: AgentRunId, reason: String?): Boolean {
        val snapshot = store.get(runId) ?: return false
        if (snapshot.status.isTerminal) return false
        updateStatus(runId, AgentRunStatus.CANCELLING, reason)
        controls[runId]?.cancelled = true
        jobs[runId]?.cancel(CancellationException(reason ?: "Agent run cancelled"))
        return true
    }

    override suspend fun pause(runId: AgentRunId): Boolean {
        val snapshot = store.get(runId) ?: return false
        if (snapshot.status.isTerminal || snapshot.status == AgentRunStatus.PAUSED) return false
        controls[runId]?.paused = true
        updateStatus(runId, AgentRunStatus.PAUSED, "Paused by user")
        return true
    }

    override suspend fun resume(runId: AgentRunId): Boolean {
        val snapshot = store.get(runId) ?: return false
        if (snapshot.status != AgentRunStatus.PAUSED) return false
        controls[runId]?.paused = false
        controls[runId]?.resumeSignal?.complete(Unit)
        controls[runId]?.resumeSignal = CompletableDeferred()
        updateStatus(runId, AgentRunStatus.EXECUTING, "Resumed by user")
        return true
    }

    override suspend fun submitApproval(
        approvalId: String,
        approved: Boolean,
        reason: String?
    ): Boolean {
        val waiter = approvals.remove(approvalId) ?: return false
        waiter.deferred.complete(approved)
        return true
    }

    private suspend fun execute(runId: AgentRunId, request: AgentRunRequest) {
        val deadline = clock() + request.maxDurationMillis
        val history = mutableListOf<ChatMessage>()
        var completedToolCalls = 0
        var stepCount = 0
        try {
            awaitResume(runId)
            updateStatus(runId, AgentRunStatus.CONTEXT_LOADING)
            updateStatus(runId, AgentRunStatus.PLANNING)
            while (true) {
                ensureActiveAndWithinLimits(runId, deadline)
                awaitResume(runId)
                if (stepCount >= request.maxSteps) {
                    finish(runId, AgentRunStatus.LIMIT_REACHED, "Agent step limit reached")
                    return
                }
                stepCount++
                val stepId = AgentStepId("turn-$stepCount")
                val step = AgentPlanStep(
                    id = stepId,
                    title = "Model turn $stepCount",
                    description = "Ask the configured model to advance the requested goal",
                    status = AgentStepStatus.RUNNING
                )
                updatePlan(runId, listOf(step))
                updateStatus(runId, AgentRunStatus.EXECUTING)
                val assistantParts = mutableListOf<ChatMessagePart>()
                val requestedCalls = mutableListOf<ChatModelEvent.ToolCall>()
                var completed = false
                var finishReason: String? = null
                val inlineTools = tools.descriptors()
                    .filter { it.executionMode == AgentToolExecutionMode.INLINE }
                val modelRequest = ChatModelRequest(
                    conversationId = ConversationId(runId.value),
                    providerId = request.providerId,
                    modelId = request.modelId,
                    systemPrompt = request.metadata["systemPrompt"]?.jsonPrimitive?.contentOrNull ?: "You are an IDE agent. Follow the user's goal and request tools only when needed. Goal: ${request.goal}",
                    messages = history.toList(),
                    context = emptyList<ChatModelContext>(),
                    options = ChatGenerationOptions(
                        temperature = request.metadata["temperature"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull(),
                        maxOutputTokens = request.metadata["maxOutputTokens"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    ),
                    tools = inlineTools.map { descriptor ->
                            ChatToolDefinition(
                                name = descriptor.id.value,
                                description = descriptor.description,
                                inputSchema = descriptor.inputSchema,
                                strict = false
                            )
                        },
                    toolChoice = if (inlineTools.isNotEmpty()) ChatToolChoice.AUTO else ChatToolChoice.NONE
                )
                withTimeout((deadline - clock()).coerceAtLeast(1L)) {
                    gateway.generate(modelRequest).collect { event ->
                        ensureActiveAndWithinLimits(runId, deadline)
                    awaitResume(runId)
                    if (completed) {
                        throw AgentExecutionException(
                            "MODEL_STREAM_PROTOCOL_ERROR",
                            "Model gateway emitted an event after its completion event"
                        )
                    }
                    when (event) {
                        is ChatModelEvent.TextDelta -> {
                            assistantParts += ChatMessagePart.Text(event.text)
                            emit(runId, AgentEvent.AssistantDelta(event.text))
                        }
                        is ChatModelEvent.ReasoningDelta -> Unit
                        is ChatModelEvent.ToolCall -> {
                            requestedCalls += event
                            emit(runId, AgentEvent.ToolCallRequested(
                                AgentInvocationId(event.callId), AgentToolId(event.name), event.arguments
                            ))
                        }
                        is ChatModelEvent.ToolResult -> Unit
                        is ChatModelEvent.Usage -> emit(runId, AgentEvent.UsageUpdated(
                            event.inputTokens, event.outputTokens, event.totalTokens
                        ))
                        is ChatModelEvent.Completed -> {
                            completed = true
                            finishReason = event.finishReason
                        }
                        is ChatModelEvent.Failed -> throw AgentModelException(
                            AgentFailure(event.code, event.message, event.retryable)
                        )
                    }
                    }
                }
                if (!completed) {
                    throw AgentModelException(
                        AgentFailure(
                            "MODEL_STREAM_INCOMPLETE",
                            "Model stream ended without an explicit completion event",
                            retryable = true
                        )
                    )
                }
                if (requestedCalls.isNotEmpty()) {
                    requestedCalls.forEach { call ->
                        assistantParts += ChatMessagePart.ToolCall(
                            callId = call.callId,
                            name = call.name,
                            arguments = call.arguments,
                            providerCallId = call.providerCallId
                        )
                    }
                    history += ChatMessage(
                        conversationId = ConversationId(runId.value),
                        role = ChatMessageRole.ASSISTANT,
                        parts = assistantParts.toList(),
                        createdAtEpochMillis = clock()
                    )
                }
                requestedCalls.forEach { call ->
                    ensureActiveAndWithinLimits(runId, deadline)
                    awaitResume(runId)
                    if (completedToolCalls >= request.maxToolCalls) {
                        finish(runId, AgentRunStatus.LIMIT_REACHED, "Tool-call limit reached")
                        return
                    }
                    val descriptorId = AgentToolId(call.name)
                    val tool = tools.find(descriptorId)
                        ?: throw AgentExecutionException("UNKNOWN_TOOL", "Model requested an unregistered tool: ${call.name}")
                    if (tool.descriptor.id != descriptorId) {
                        throw AgentExecutionException("TOOL_REGISTRY_MISMATCH", "Tool registry returned a descriptor with a different ID")
                    }
                    if (tool.descriptor.executionMode != AgentToolExecutionMode.INLINE) {
                        throw AgentExecutionException(
                            "UNSUPPORTED_TOOL_EXECUTION_MODE",
                            "Only INLINE tool execution is supported by this runtime version"
                        )
                    }
                    validateArguments(descriptorId, call.arguments, tool.descriptor.inputSchema)
                    val invocationId = AgentInvocationId(call.callId)
                    val invocation = AgentToolInvocation(
                        invocationId = invocationId,
                        runId = runId,
                        stepId = stepId,
                        toolId = descriptorId,
                        arguments = call.arguments,
                        workspaceId = request.workspaceId,
                        requestedAtEpochMillis = clock()
                    )
                    val permission = permissions.evaluate(AgentPermissionRequest(
                        runId = runId,
                        permissionProfileId = request.permissionProfileId,
                        invocation = invocation,
                        descriptor = tool.descriptor,
                        targetSummary = "${tool.descriptor.title}: ${call.arguments}",
                        requestedCapabilities = tool.descriptor.requiredCapabilities
                    ))
                    if (permission.decision == AgentPermissionDecision.DENY) {
                        throw AgentExecutionException(
                            "TOOL_PERMISSION_DENIED", permission.reason.ifBlank { "Tool execution denied" }
                        )
                    }
                    var effectiveGrantedCapabilities: Set<String> = emptySet()
                    when (permission.decision) {
                        AgentPermissionDecision.ALLOW -> {
                            effectiveGrantedCapabilities =
                                permission.grantedCapabilities.intersect(tool.descriptor.requiredCapabilities)
                            if (!effectiveGrantedCapabilities.containsAll(tool.descriptor.requiredCapabilities)) {
                                throw AgentExecutionException(
                                    "TOOL_CAPABILITY_NOT_GRANTED",
                                    "Permission gate did not grant every capability required by tool '${descriptorId.value}'"
                                )
                            }
                        }
                        AgentPermissionDecision.REQUIRE_APPROVAL -> {
                            require(permission.grantedCapabilities.isEmpty()) {
                                "Permission gate must not grant capabilities before approval"
                            }
                        }
                        AgentPermissionDecision.DENY -> error("Denied permission must be handled before capability evaluation")
                    }
                    val requiresApproval = tool.descriptor.requiresApproval ||
                        permission.decision == AgentPermissionDecision.REQUIRE_APPROVAL
                    when {
                        requiresApproval -> {
                            val approvalId = permission.approvalId ?: UUID.randomUUID().toString()
                            val expiresAt = permission.expiresAtEpochMillis
                                ?: (clock() + defaultApprovalTimeoutMillis)
                            val approval = CompletableDeferred<Boolean>()
                            check(approvals.putIfAbsent(approvalId, ApprovalWaiter(runId, approval)) == null) {
                                "Duplicate approval identifier"
                            }
                            updateStatus(runId, AgentRunStatus.AWAITING_APPROVAL)
                            emit(runId, AgentEvent.ApprovalRequested(
                                approvalId, invocationId, descriptorId, permission.reason, expiresAt
                            ))
                            val approvalWaitMillis = minOf(
                                (expiresAt - clock()).coerceAtLeast(1L),
                                (deadline - clock()).coerceAtLeast(1L)
                            )
                            val approved = try {
                                withTimeoutOrNull(approvalWaitMillis) {
                                    approval.await()
                                } ?: false
                            } finally {
                                approvals.remove(approvalId)
                            }
                            if (!approved) {
                                if (clock() >= deadline) {
                                    throw AgentExecutionException("AGENT_TIMEOUT", "Agent run exceeded its duration limit while awaiting approval")
                                }
                                throw AgentExecutionException(
                                    "TOOL_APPROVAL_REJECTED", "Tool approval was rejected or expired"
                                )
                            }
                            awaitResume(runId)
                            effectiveGrantedCapabilities = tool.descriptor.requiredCapabilities
                            updateStatus(runId, AgentRunStatus.EXECUTING)
                        }
                        permission.decision == AgentPermissionDecision.ALLOW -> Unit
                    }
                    ensureActiveAndWithinLimits(runId, deadline)
                    emit(runId, AgentEvent.ToolCallStarted(invocationId, descriptorId))
                    val remainingRunMillis = (deadline - clock()).coerceAtLeast(1L)
                    val toolTimeoutMillis = minOf(tool.descriptor.timeoutMillis, remainingRunMillis)
                    val result = try {
                        withTimeout(toolTimeoutMillis) {
                            tool.execute(
                                invocation,
                                AgentToolExecutionContext(
                                    runId = runId,
                                    workspaceId = request.workspaceId,
                                    workingDirectory = request.metadata["workingDirectory"]?.jsonPrimitive?.contentOrNull,
                                    grantedCapabilities = effectiveGrantedCapabilities,
                                    cancellationTokenId = runId.value,
                                    deadlineEpochMillis = deadline
                                )
                            )
                        }.bounded(tool.descriptor.maxOutputBytes)
                    } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                        val code = if (remainingRunMillis <= tool.descriptor.timeoutMillis) "AGENT_TIMEOUT" else "TOOL_TIMEOUT"
                        throw AgentExecutionException(code, "Tool '${descriptorId.value}' exceeded its execution deadline")
                    }
                    awaitResume(runId)
                    completedToolCalls++
                    updateToolCallCount(runId, completedToolCalls)
                    emit(runId, AgentEvent.ToolCallCompleted(invocationId, result))
                    history += ChatMessage(
                        conversationId = ConversationId(runId.value),
                        role = ChatMessageRole.TOOL,
                        parts = listOf(ChatMessagePart.ToolResult(
                            callId = call.callId,
                            name = call.name,
                            content = result.content,
                            isError = result.isError
                        )),
                        createdAtEpochMillis = clock()
                    )
                }
                updatePlan(runId, listOf(step.copy(status = AgentStepStatus.SUCCEEDED)))
                awaitResume(runId)
                updateStatus(runId, AgentRunStatus.OBSERVING)
                if (requestedCalls.isEmpty()) {
                    finish(runId, AgentRunStatus.SUCCEEDED, assistantParts
                        .filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text }
                        .takeIf(String::isNotBlank))
                    return
                }
                updateStatus(runId, AgentRunStatus.EVALUATING, finishReason)
            }
        } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
            finishFailure(runId, AgentFailure("AGENT_TIMEOUT", "Agent or tool execution timed out", true))
        } catch (cancelled: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                finish(runId, AgentRunStatus.CANCELLED, cancelled.message)
            }
            throw cancelled
        } catch (failure: AgentModelException) {
            finishFailure(runId, failure.failure)
        } catch (failure: AgentExecutionException) {
            finishFailure(runId, AgentFailure(failure.code, failure.message ?: failure.code, false))
        } catch (failure: Exception) {
            finishFailure(runId, AgentFailure("AGENT_RUNTIME_ERROR", failure.message ?: "Agent execution failed", false,
                failure::class.qualifiedName))
        } finally {
            approvals.entries.removeIf { entry ->
                if (entry.value.runId == runId) {
                    entry.value.deferred.cancel()
                    true
                } else {
                    false
                }
            }
        }
    }

    private suspend fun ensureActiveAndWithinLimits(runId: AgentRunId, deadline: Long) {
        currentCoroutineContext().ensureActive()
        if (clock() >= deadline) throw AgentExecutionException("AGENT_TIMEOUT", "Agent run exceeded its duration limit")
        if (controls[runId]?.cancelled == true) throw CancellationException("Agent run cancelled")
    }

    private suspend fun awaitResume(runId: AgentRunId) {
        val control = controls[runId] ?: return
        while (control.paused) {
            val signal = control.resumeSignal
            signal.await()
        }
    }

    private suspend fun updateStatus(runId: AgentRunId, status: AgentRunStatus, reason: String? = null) {
        stateMutex.withLock {
            val old = store.get(runId) ?: return@withLock
            if (old.status.isTerminal || old.status == status) return@withLock
            if (status != AgentRunStatus.PAUSED && controls[runId]?.paused == true) return@withLock
            store.update(old.copy(
                status = status,
                updatedAtEpochMillis = clock().coerceAtLeast(old.updatedAtEpochMillis)
            ))
            appendEventLocked(runId, AgentEvent.RunStatusChanged(old.status, status, reason))
        }
    }

    private suspend fun updateToolCallCount(runId: AgentRunId, completedToolCalls: Int) {
        stateMutex.withLock {
            val old = store.get(runId) ?: return@withLock
            store.update(old.copy(
                completedToolCalls = completedToolCalls,
                updatedAtEpochMillis = clock().coerceAtLeast(old.updatedAtEpochMillis)
            ))
        }
    }

    private suspend fun updatePlan(runId: AgentRunId, plan: List<AgentPlanStep>) {
        stateMutex.withLock {
            val old = store.get(runId) ?: return@withLock
            store.update(old.copy(
                plan = plan,
                currentStepId = plan.firstOrNull()?.id,
                updatedAtEpochMillis = clock().coerceAtLeast(old.updatedAtEpochMillis)
            ))
            appendEventLocked(runId, AgentEvent.PlanUpdated(plan))
        }
    }

    private suspend fun emit(runId: AgentRunId, event: AgentEvent) {
        stateMutex.withLock { appendEventLocked(runId, event) }
    }

    private suspend fun appendEventLocked(runId: AgentRunId, event: AgentEvent) {
        val snapshot = store.get(runId) ?: return
        val envelope = AgentEventEnvelope(
            runId = runId,
            sequence = snapshot.sequence + 1,
            occurredAtEpochMillis = clock().coerceAtLeast(snapshot.updatedAtEpochMillis).coerceAtLeast(1L),
            event = event
        )
        store.append(envelope)
    }

    private suspend fun finish(runId: AgentRunId, status: AgentRunStatus, summary: String?) {
        stateMutex.withLock {
            val current = store.get(runId) ?: return@withLock
            if (current.status.isTerminal) return@withLock
            val terminalStepStatus = when (status) {
                AgentRunStatus.CANCELLED -> AgentStepStatus.CANCELLED
                AgentRunStatus.LIMIT_REACHED -> AgentStepStatus.SKIPPED
                else -> null
            }
            val terminalPlan = if (terminalStepStatus == null) current.plan else current.plan.map { step ->
                if (step.status == AgentStepStatus.RUNNING || step.status == AgentStepStatus.AWAITING_APPROVAL) {
                    step.copy(status = terminalStepStatus)
                } else {
                    step
                }
            }
            store.update(current.copy(
                status = status,
                plan = terminalPlan,
                updatedAtEpochMillis = clock().coerceAtLeast(current.updatedAtEpochMillis)
            ))
            if (terminalPlan != current.plan) {
                appendEventLocked(runId, AgentEvent.PlanUpdated(terminalPlan))
            }
            appendEventLocked(runId, AgentEvent.RunStatusChanged(current.status, status, summary))
            appendEventLocked(runId, AgentEvent.RunFinished(status, summary))
        }
        controls.remove(runId)
    }

    private suspend fun finishFailure(runId: AgentRunId, failure: AgentFailure) {
        stateMutex.withLock {
            val current = store.get(runId) ?: return@withLock
            if (current.status.isTerminal) return@withLock
            val failedPlan = current.plan.map { step ->
                if (step.status == AgentStepStatus.RUNNING || step.status == AgentStepStatus.AWAITING_APPROVAL) {
                    step.copy(status = AgentStepStatus.FAILED)
                } else {
                    step
                }
            }
            store.update(current.copy(
                status = AgentRunStatus.FAILED,
                plan = failedPlan,
                failure = failure,
                updatedAtEpochMillis = clock().coerceAtLeast(current.updatedAtEpochMillis)
            ))
            if (failedPlan != current.plan) {
                appendEventLocked(runId, AgentEvent.PlanUpdated(failedPlan))
            }
            appendEventLocked(runId, AgentEvent.RunStatusChanged(current.status, AgentRunStatus.FAILED, failure.message))
            appendEventLocked(runId, AgentEvent.RunFinished(AgentRunStatus.FAILED, failure.message))
        }
        controls.remove(runId)
    }

    private fun validateArguments(toolId: AgentToolId, args: kotlinx.serialization.json.JsonObject, schema: kotlinx.serialization.json.JsonObject) {
        val rootType = schema["type"]?.let {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content
                ?: throw AgentExecutionException("INVALID_TOOL_SCHEMA", "Tool '${toolId.value}' has an invalid root schema type")
        }
        if (rootType != null && rootType != "object") {
            throw AgentExecutionException("INVALID_TOOL_SCHEMA", "Tool '${toolId.value}' input schema root must be an object")
        }
        val required = schema["required"] as? kotlinx.serialization.json.JsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
        required.forEach { element ->
            val key = (element as? kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it.isString }?.content
                ?: throw AgentExecutionException("INVALID_TOOL_SCHEMA", "Tool '${toolId.value}' required entries must be strings")
            if (key !in args) {
                throw AgentExecutionException("INVALID_TOOL_ARGUMENTS", "Tool '${toolId.value}' is missing required argument '$key'")
            }
        }
        val properties = schema["properties"] as? kotlinx.serialization.json.JsonObject
        if (schema["additionalProperties"]?.toString() == "false" && properties != null) {
            if (!args.keys.all { it in properties }) {
                throw AgentExecutionException("INVALID_TOOL_ARGUMENTS", "Tool '${toolId.value}' received an undeclared argument")
            }
        }
        properties?.forEach { (key, propertySchema) ->
            val value = args[key] ?: return@forEach
            val expected = (propertySchema as? kotlinx.serialization.json.JsonObject)
                ?.get("type")?.let {
                    (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content
                        ?: throw AgentExecutionException("INVALID_TOOL_SCHEMA", "Tool '${toolId.value}' property '$key' has an invalid type")
                }
            if (expected != null && expected !in setOf("string", "number", "integer", "boolean", "object", "array")) {
                throw AgentExecutionException("UNSUPPORTED_TOOL_SCHEMA", "Tool '${toolId.value}' property '$key' uses unsupported type '$expected'")
            }
            val valid = when (expected) {
                "string" -> value is kotlinx.serialization.json.JsonPrimitive && value.isString
                "number", "integer" -> value is kotlinx.serialization.json.JsonPrimitive &&
                    value.content.toDoubleOrNull() != null &&
                    (expected != "integer" || value.content.toLongOrNull() != null)
                "boolean" -> value is kotlinx.serialization.json.JsonPrimitive &&
                    (value.content == "true" || value.content == "false")
                "object" -> value is kotlinx.serialization.json.JsonObject
                "array" -> value is kotlinx.serialization.json.JsonArray
                else -> true
            }
            if (!valid) {
                throw AgentExecutionException("INVALID_TOOL_ARGUMENTS", "Tool '${toolId.value}' argument '$key' must be $expected")
            }
        }
    }

    private fun AgentToolResult.bounded(maxOutputBytes: Long): AgentToolResult {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size.toLong() <= maxOutputBytes) return this
        var end = maxOutputBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        while (end > 0) {
            try {
                val safeContent = decoder.reset().decode(ByteBuffer.wrap(bytes, 0, end)).toString()
                return copy(content = safeContent, truncated = true)
            } catch (_: java.nio.charset.CharacterCodingException) {
                end--
            }
        }
        return copy(content = "", truncated = true)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            jobs.values.forEach { it.cancel() }
            approvals.values.forEach { it.deferred.cancel() }
            runtimeJob.cancel()
        }
    }

    private data class ApprovalWaiter(
        val runId: AgentRunId,
        val deferred: CompletableDeferred<Boolean>
    )

    private class RunControl {
        @Volatile var paused: Boolean = false
        @Volatile var cancelled: Boolean = false
        @Volatile var resumeSignal: CompletableDeferred<Unit> = CompletableDeferred()
    }

    private class AgentModelException(val failure: AgentFailure) : RuntimeException(failure.message)
    private class AgentExecutionException(val code: String, message: String) : RuntimeException(message)
}
