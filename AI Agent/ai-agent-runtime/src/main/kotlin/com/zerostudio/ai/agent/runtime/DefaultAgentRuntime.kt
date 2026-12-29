package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.planner.AgentEvaluationContext
import com.zerostudio.ai.agent.planner.AgentEvaluationDecision
import com.zerostudio.ai.agent.planner.AgentEvaluationEvidence
import com.zerostudio.ai.agent.planner.AgentEvaluator
import com.zerostudio.ai.agent.planner.ConservativeAgentEvaluator
import com.zerostudio.ai.agent.planner.AgentPlanner
import com.zerostudio.ai.agent.planner.AgentPlanningContext
import com.zerostudio.ai.agent.planner.AgentPlanningObservation
import com.zerostudio.ai.agent.planner.SingleGoalAgentPlanner
import com.zerostudio.ai.agent.planner.ValidatingAgentEvaluator
import com.zerostudio.ai.agent.planner.ValidatingAgentPlanner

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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
    private val defaultApprovalTimeoutMillis: Long = 5 * 60 * 1_000L,
    private val recoveryStore: AgentRunRecoveryStore? = null,
    private val recoveryLeaseMillis: Long = 60_000L,
    private val planner: AgentPlanner = SingleGoalAgentPlanner(),
    private val evaluator: AgentEvaluator = ConservativeAgentEvaluator(),
    private val evaluationEvidenceProvider: suspend (AgentRunRequest, List<AgentPlanStep>) -> List<AgentEvaluationEvidence> = { _, _ -> emptyList() },
    private val contextSourceProvider: suspend (AgentRunRequest, List<AgentPlanStep>) -> List<AgentContextSource> = { _, _ -> emptyList() },
    private val contextAssembly: AgentContextAssembly = AgentContextAssembly(),
    private val evidencePipeline: AgentEvidencePipeline? = null,
    private val evidenceCandidateProvider: suspend (AgentRunRequest, List<AgentPlanStep>) -> List<AgentEvidenceCandidate> = { _, _ -> emptyList() },
) : AgentRuntime, AutoCloseable {
    private val runtimeJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + runtimeJob)
    private val jobs = ConcurrentHashMap<AgentRunId, Job>()
    private val approvals = ConcurrentHashMap<String, ApprovalWaiter>()
    private val controls = ConcurrentHashMap<AgentRunId, RunControl>()
    private val stateMutex = Mutex()
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val schemaValidator = AgentJsonSchemaValidator()
    private val startLock = Any()
    private var activeStarts = 0
    private var startsDrained = CompletableDeferred<Unit>().also { it.complete(Unit) }
    private val termination = CompletableDeferred<Unit>()

    init {
        runtimeJob.invokeOnCompletion {
            val pendingStarts = synchronized(startLock) { startsDrained }
            pendingStarts.invokeOnCompletion { termination.complete(Unit) }
        }
    }

    override suspend fun start(request: AgentRunRequest): AgentRunSnapshot {
        beginStart()
        var createdRunId: AgentRunId? = null
        try {
            check(!closed.get() && runtimeJob.isActive) { "Agent runtime is closed" }
            val runId = AgentRunId(UUID.randomUUID().toString())
            createdRunId = runId
            val now = clock()
            val snapshot = AgentRunSnapshot(
                runId = runId,
                agentId = request.agentId,
                workspaceId = request.workspaceId,
                status = AgentRunStatus.CREATED,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                sequence = 0,
            )
            store.create(snapshot)
            controls[runId] = RunControl()
            recoveryStore?.let { recovery ->
                val checkpoint = AgentRunRecoveryCheckpoint(
                    runId = runId,
                    request = request,
                    checkpointVersion = 1L,
                    createdAtEpochMillis = now.coerceAtLeast(1L),
                    updatedAtEpochMillis = now.coerceAtLeast(1L),
                    deadlineEpochMillis = Math.addExact(now.coerceAtLeast(1L), request.maxDurationMillis),
                    completedSteps = 0,
                    completedToolCalls = 0,
                    modelTurnIndex = 0,
                    conversationStateSchema = RECOVERY_CONVERSATION_SCHEMA,
                    conversationState = emptyRecoveryState(),
                    safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
                )
                check(recovery.saveCheckpoint(checkpoint, expectedVersion = null)) {
                    "Could not persist initial Agent recovery checkpoint"
                }
            }
            emit(runId, AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED))
            if (closed.get() || !runtimeJob.isActive) {
                finish(runId, AgentRunStatus.CANCELLED, "Runtime closed before execution started")
                return store.get(runId) ?: snapshot
            }
            val job = scope.launch(start = CoroutineStart.LAZY) { execute(runId, request) }
            jobs[runId] = job
            job.invokeOnCompletion { jobs.remove(runId, job) }
            if (!job.start()) {
                jobs.remove(runId, job)
                finish(runId, AgentRunStatus.CANCELLED, "Runtime closed before execution could start")
            }
            return store.get(runId) ?: snapshot
        } catch (failure: Throwable) {
            createdRunId?.let { runId ->
                withContext(NonCancellable) {
                    jobs[runId]?.cancelAndJoin()
                    val terminalStatus = if (failure is CancellationException) {
                        AgentRunStatus.CANCELLED
                    } else {
                        AgentRunStatus.FAILED
                    }
                    finish(runId, terminalStatus, failure.message ?: "Agent run startup failed")
                }
            }
            throw failure
        } finally {
            endStart()
        }
    }

    private fun beginStart() {
        synchronized(startLock) {
            check(!closed.get() && runtimeJob.isActive) { "Agent runtime is closed" }
            if (activeStarts == 0) startsDrained = CompletableDeferred()
            activeStarts++
        }
    }

    private fun endStart() {
        synchronized(startLock) {
            check(activeStarts > 0) { "Agent runtime start counter underflow" }
            activeStarts--
            if (activeStarts == 0) startsDrained.complete(Unit)
        }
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
        reason: String?,
        invocationDigest: String?,
    ): Boolean {
        val waiter = approvals[approvalId] ?: return false
        if (invocationDigest.isNullOrBlank() || invocationDigest != waiter.invocationDigest) return false
        permissions.recordApproval(approvalId, approved, reason)
        if (!approvals.remove(approvalId, waiter)) return false
        return waiter.deferred.complete(approved)
    }

    /**
     * Restores all unfinished runs that have a durable checkpoint. Runs with ambiguous tool
     * outcomes or changed tool descriptors are reported as blocked and are never replayed.
     */
    suspend fun recoverUnfinishedRuns(): List<AgentRunRecoveryCoordinatorResult> {
        check(!closed.get()) { "Agent runtime is closed" }
        val recovery = recoveryStore ?: return emptyList()
        val coordinator = AgentRunRecoveryCoordinator(
            recoveryStore = recovery,
            tools = tools,
            leaseDurationMillis = recoveryLeaseMillis,
            handler = AgentRunRecoveryHandler { checkpoint, _ ->
                val existing = store.get(checkpoint.runId)
                    ?: error("Cannot recover a run without its durable AgentRunSnapshot")
                require(!existing.status.isTerminal) { "Cannot recover a terminal Agent run" }
                controls[checkpoint.runId] = RunControl()
                execute(checkpoint.runId, checkpoint.request, checkpoint)
            },
        )
        return recovery.checkpoints()
            .filter { checkpoint -> store.get(checkpoint.runId)?.status?.isTerminal == false }
            .sortedBy { it.createdAtEpochMillis }
            .map { checkpoint -> coordinator.recover(checkpoint.runId) }
    }

    private suspend fun execute(
        runId: AgentRunId,
        request: AgentRunRequest,
        restoredCheckpoint: AgentRunRecoveryCheckpoint? = null,
    ) {
        val deadline = restoredCheckpoint?.deadlineEpochMillis
            ?: Math.addExact(clock(), request.maxDurationMillis)
        val history = restoredCheckpoint?.conversationState?.get("history")
            ?.let { Json.decodeFromJsonElement(ListSerializer(ChatMessage.serializer()), it) }
            ?.toMutableList() ?: mutableListOf()
        var completedToolCalls = restoredCheckpoint?.completedToolCalls ?: 0
        var stepCount = restoredCheckpoint?.completedSteps ?: 0
        var pendingToolCalls = restoredCheckpoint?.conversationState?.get("pendingToolCalls")
            ?.let { Json.decodeFromJsonElement(ListSerializer(RecoveryPendingToolCall.serializer()), it) }
            ?.map { it.toEvent() }?.toMutableList() ?: mutableListOf()
        if (pendingToolCalls.isNotEmpty()) {
            stepCount = (stepCount - 1).coerceAtLeast(0)
        }
        require(
            restoredCheckpoint == null ||
                restoredCheckpoint.conversationStateSchema == RECOVERY_CONVERSATION_SCHEMA
        ) { "Unsupported Agent recovery conversation-state schema" }
        var restoredAssistantText = restoredCheckpoint?.conversationState?.get("assistantText")
            ?.jsonPrimitive?.contentOrNull.orEmpty()
        var activePlan: List<AgentPlanStep> = emptyList()
        var planStepCursor = 0
        var evaluationCount = 0
        if (
            restoredCheckpoint != null &&
            pendingToolCalls.isEmpty() &&
            restoredCheckpoint.safePoint == AgentRecoverySafePoint.MODEL_TURN_COMMITTED &&
            restoredAssistantText.isNotBlank()
        ) {
            history += ChatMessage(
                conversationId = ConversationId(runId.value),
                role = ChatMessageRole.ASSISTANT,
                parts = listOf(ChatMessagePart.Text(restoredAssistantText)),
                createdAtEpochMillis = clock().coerceAtLeast(1L),
            )
            restoredAssistantText = ""
        }
        try {
            awaitResume(runId)
            updateStatus(runId, AgentRunStatus.CONTEXT_LOADING)
            updateStatus(runId, AgentRunStatus.PLANNING)
            val persistedPlan = store.get(runId)?.plan.orEmpty()
            activePlan = if (persistedPlan.isNotEmpty()) {
                persistedPlan
            } else {
                ValidatingAgentPlanner(planner).createPlan(
                    request,
                    AgentPlanningContext(contextSnapshotId = null, observations = emptyList()),
                ).steps
            }
            planStepCursor = activePlan.indexOfFirst { it.status != AgentStepStatus.SUCCEEDED }
                .let { if (it < 0) activePlan.size else it }
            updatePlan(runId, activePlan)
            while (true) {
                ensureActiveAndWithinLimits(runId, deadline)
                awaitResume(runId)
                if (stepCount >= request.maxSteps) {
                    finish(runId, AgentRunStatus.LIMIT_REACHED, "Agent step limit reached")
                    return
                }
                stepCount++
                val plannedStep = activePlan.getOrNull(planStepCursor)
                val step = plannedStep?.copy(status = AgentStepStatus.RUNNING)
                    ?: AgentPlanStep(
                        id = AgentStepId("turn-$stepCount"),
                        title = "Model turn $stepCount",
                        description = "Ask the configured model to advance the requested goal",
                        status = AgentStepStatus.RUNNING,
                    )
                val stepId = step.id
                if (activePlan.none { it.id == step.id }) {
                    activePlan = activePlan + step
                } else {
                    activePlan = activePlan.map { existing -> if (existing.id == step.id) step else existing }
                }
                updatePlan(runId, activePlan)
                updateStatus(runId, AgentRunStatus.EXECUTING)
                val assistantParts = mutableListOf<ChatMessagePart>()
                val requestedCalls = mutableListOf<ChatModelEvent.ToolCall>()
                var completed = false
                var finishReason: String? = null
                if (pendingToolCalls.isNotEmpty()) {
                    requestedCalls += pendingToolCalls
                    if (restoredAssistantText.isNotBlank()) {
                        assistantParts += ChatMessagePart.Text(restoredAssistantText)
                    }
                    completed = true
                }
                val inlineTools = tools.descriptors()
                    .filter { it.executionMode == AgentToolExecutionMode.INLINE }
                val assembledContext = contextAssembly.assemble(
                    contextSourceProvider(request, activePlan) + AgentContextSource(
                        sourceId = "agent-plan",
                        content = activePlan.joinToString("\\n") { stepItem ->
                            "${stepItem.id.value}: ${stepItem.title} — ${stepItem.description} [${stepItem.status}]"
                        },
                        kind = AgentContextSourceKind.PLAN,
                        trust = AgentContextTrust.TRUSTED,
                        revision = activePlan.joinToString(",") { "${it.id.value}:${it.status}" },
                        priority = 100,
                    ),
                )
                val modelRequest = ChatModelRequest(
                    conversationId = ConversationId(runId.value),
                    providerId = request.providerId,
                    modelId = request.modelId,
                    systemPrompt = request.metadata["systemPrompt"]?.jsonPrimitive?.contentOrNull ?: "You are an IDE agent. Follow the user's goal and request tools only when needed. Goal: ${request.goal}",
                    messages = history.toList(),
                    context = assembledContext.contexts,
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
                if (pendingToolCalls.isEmpty()) {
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
                    if (pendingToolCalls.isEmpty()) {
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
                    pendingToolCalls = requestedCalls.toMutableList()
                    persistRecoveryCheckpoint(
                        runId = runId,
                        request = request,
                        deadline = deadline,
                        completedSteps = stepCount,
                        completedToolCalls = completedToolCalls,
                        modelTurnIndex = stepCount,
                        history = history,
                        pendingCalls = pendingToolCalls,
                        assistantText = assistantParts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text },
                        safePoint = AgentRecoverySafePoint.TOOL_BATCH_PENDING,
                    )
                } else {
                    persistRecoveryCheckpoint(
                        runId = runId,
                        request = request,
                        deadline = deadline,
                        completedSteps = stepCount,
                        completedToolCalls = completedToolCalls,
                        modelTurnIndex = stepCount,
                        history = history,
                        pendingCalls = emptyList(),
                        assistantText = assistantParts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text },
                        safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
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
                    val priorInvocation = recoveryStore?.invocations(runId)
                        ?.firstOrNull { it.invocationId == invocationId.value }
                    if (priorInvocation?.state == AgentToolInvocationRecoveryState.COMPLETED) {
                        val persisted = priorInvocation.result
                            ?: throw AgentExecutionException("RECOVERY_RESULT_MISSING", "Completed tool invocation has no durable result")
                        val restoredResult = decodeToolResult(persisted)
                        completedToolCalls++
                        updateToolCallCount(runId, completedToolCalls)
                        history += toolResultMessage(runId, call, restoredResult)
                        pendingToolCalls.removeAll { it.callId == call.callId }
                        persistRecoveryCheckpoint(
                            runId, request, deadline, stepCount, completedToolCalls, stepCount,
                            history, pendingToolCalls, restoredAssistantText,
                            AgentRecoverySafePoint.TOOL_RESULT_COMMITTED,
                        )
                        return@forEach
                    }
                    if (priorInvocation != null && priorInvocation.state != AgentToolInvocationRecoveryState.PREPARED) {
                        throw AgentExecutionException("RECOVERY_INVOCATION_NOT_REPLAYABLE", "Tool invocation is not in a replay-safe PREPARED state")
                    }
                    val permissionRequest = AgentPermissionRequest(
                        runId = runId,
                        permissionProfileId = request.permissionProfileId,
                        invocation = invocation,
                        descriptor = tool.descriptor,
                        targetSummary = "${tool.descriptor.title}: ${call.arguments}",
                        requestedCapabilities = tool.descriptor.requiredCapabilities,
                    )
                    val permission = permissions.evaluate(permissionRequest)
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
                            val invocationDigest = permission.invocationDigest
                                ?: AgentInvocationDigest.compute(permissionRequest, expiresAt)
                            val approval = CompletableDeferred<Boolean>()
                            check(approvals.putIfAbsent(
                                approvalId,
                                ApprovalWaiter(runId, invocationDigest, approval),
                            ) == null) {
                                "Duplicate approval identifier"
                            }
                            updateStatus(runId, AgentRunStatus.AWAITING_APPROVAL)
                            emit(runId, AgentEvent.ApprovalRequested(
                                approvalId = approvalId,
                                invocationId = invocationId,
                                toolId = descriptorId,
                                summary = permissionRequest.targetSummary + " — " + permission.reason,
                                expiresAtEpochMillis = expiresAt,
                                invocationDigest = invocationDigest,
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
                                if (approvals.remove(approvalId) != null) {
                                    withContext(NonCancellable) {
                                        permissions.recordApproval(
                                            approvalId = approvalId,
                                            approved = false,
                                            reason = "APPROVAL_EXPIRED_OR_CANCELLED",
                                        )
                                    }
                                }
                            }
                            if (approved && AgentInvocationDigest.compute(permissionRequest, expiresAt) != invocationDigest) {
                                throw AgentExecutionException(
                                    "APPROVAL_DIGEST_MISMATCH",
                                    "Approved tool operation no longer matches its immutable invocation digest",
                                )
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
                    val leasedRegistry = tools as? LeasedAgentToolRegistry
                    val toolLease = leasedRegistry?.acquire(descriptorId)
                    val executionTool = when {
                        leasedRegistry == null -> tool
                        toolLease != null -> toolLease.tool
                        else -> throw AgentExecutionException(
                            "TOOL_UNAVAILABLE",
                            "Tool '" + descriptorId.value + "' was removed before execution",
                        )
                    }
                    if (executionTool.descriptor.id != descriptorId ||
                        executionTool.descriptor.version != tool.descriptor.version
                    ) {
                        toolLease?.close()
                        throw AgentExecutionException(
                            "TOOL_VERSION_CHANGED",
                            "Tool descriptor changed while approval or permission checks were pending",
                        )
                    }
                    try {
                    val ledger = recoveryStore
                    if (ledger != null) {
                        val prepared = priorInvocation ?: AgentToolInvocationRecoveryRecord(
                            runId = runId,
                            invocationId = invocationId.value,
                            toolId = descriptorId,
                            toolDescriptorVersion = executionTool.descriptor.version,
                            state = AgentToolInvocationRecoveryState.PREPARED,
                            arguments = call.arguments,
                            updatedAtEpochMillis = clock().coerceAtLeast(1L),
                        )
                        if (priorInvocation == null) {
                            check(ledger.insertInvocation(prepared)) {
                                "Tool invocation ledger identity already exists"
                            }
                        }
                        val started = prepared.copy(
                            state = AgentToolInvocationRecoveryState.STARTED,
                            updatedAtEpochMillis = clock().coerceAtLeast(prepared.updatedAtEpochMillis),
                        )
                        check(ledger.transitionInvocation(
                            runId, invocationId.value, AgentToolInvocationRecoveryState.PREPARED, started
                        )) { "Could not durably mark tool invocation STARTED" }
                    }
                    emit(runId, AgentEvent.ToolCallStarted(invocationId, descriptorId))
                    val remainingRunMillis = (deadline - clock()).coerceAtLeast(1L)
                    val toolTimeoutMillis = minOf(executionTool.descriptor.timeoutMillis, remainingRunMillis)
                    val result = try {
                        withTimeout(toolTimeoutMillis) {
                            executionTool.execute(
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
                        }.bounded(executionTool.descriptor.maxOutputBytes)
                    } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                        val code = if (remainingRunMillis <= executionTool.descriptor.timeoutMillis) "AGENT_TIMEOUT" else "TOOL_TIMEOUT"
                        throw AgentExecutionException(code, "Tool '${descriptorId.value}' exceeded its execution deadline")
                    }
                    awaitResume(runId)
                    if (ledger != null) {
                        val started = ledger.invocations(runId).firstOrNull { it.invocationId == invocationId.value }
                            ?: error("Started tool invocation ledger record disappeared")
                        val completedRecord = started.copy(
                            state = AgentToolInvocationRecoveryState.COMPLETED,
                            result = encodeToolResult(result),
                            updatedAtEpochMillis = clock().coerceAtLeast(started.updatedAtEpochMillis),
                        )
                        check(ledger.transitionInvocation(
                            runId, invocationId.value, AgentToolInvocationRecoveryState.STARTED, completedRecord
                        )) { "Could not durably commit tool invocation result" }
                    }
                    completedToolCalls++
                    updateToolCallCount(runId, completedToolCalls)
                    emit(runId, AgentEvent.ToolCallCompleted(invocationId, result))
                    history += toolResultMessage(runId, call, result)
                    pendingToolCalls.removeAll { it.callId == call.callId }
                    persistRecoveryCheckpoint(
                        runId, request, deadline, stepCount, completedToolCalls, stepCount,
                        history, pendingToolCalls, restoredAssistantText,
                        AgentRecoverySafePoint.TOOL_RESULT_COMMITTED,
                    )
                    } finally {
                        toolLease?.close()
                    }
                }
                restoredAssistantText = ""
                activePlan = if (activePlan.any { it.id == step.id }) {
                    activePlan.map { existing ->
                        if (existing.id == step.id) step.copy(status = AgentStepStatus.SUCCEEDED) else existing
                    }
                } else {
                    activePlan + step.copy(status = AgentStepStatus.SUCCEEDED)
                }
                if (plannedStep != null) planStepCursor++
                updatePlan(runId, activePlan)
                awaitResume(runId)
                updateStatus(runId, AgentRunStatus.OBSERVING)
                if (requestedCalls.isEmpty()) {
                    val evidence = evidencePipeline?.verify(
                        evidenceCandidateProvider(request, activePlan),
                    )?.accepted ?: evaluationEvidenceProvider(request, activePlan)
                    val evaluation = ValidatingAgentEvaluator(evaluator).evaluate(
                        request,
                        AgentEvaluationContext(
                            currentPlan = activePlan,
                            completedStepIds = activePlan
                                .filter { it.status == AgentStepStatus.SUCCEEDED }
                                .map { it.id.value }
                                .toSet(),
                            evidence = evidence,
                            previousEvaluationCount = evaluationCount++,
                        ),
                    )
                    when (evaluation.decision) {
                        AgentEvaluationDecision.COMPLETE -> {
                            finish(runId, AgentRunStatus.SUCCEEDED, evaluation.summary)
                            return
                        }
                        AgentEvaluationDecision.FAIL -> {
                            finishFailure(
                                runId,
                                AgentFailure(
                                    code = "AGENT_EVALUATION_FAILED",
                                    message = evaluation.rationale,
                                    retryable = false,
                                ),
                            )
                            return
                        }
                        AgentEvaluationDecision.CONTINUE -> {
                            history += ChatMessage(
                                conversationId = ConversationId(runId.value),
                                role = ChatMessageRole.ASSISTANT,
                                parts = assistantParts.toList(),
                                createdAtEpochMillis = clock().coerceAtLeast(1L),
                            )
                            updateStatus(runId, AgentRunStatus.EVALUATING, evaluation.rationale)
                        }
                        AgentEvaluationDecision.REPLAN -> {
                            history += ChatMessage(
                                conversationId = ConversationId(runId.value),
                                role = ChatMessageRole.ASSISTANT,
                                parts = assistantParts.toList(),
                                createdAtEpochMillis = clock().coerceAtLeast(1L),
                            )
                            val completedIds = activePlan
                                .filter { it.status == AgentStepStatus.SUCCEEDED }
                                .map { it.id.value }
                                .toSet()
                            val proposal = ValidatingAgentPlanner(planner).createPlan(
                                request,
                                AgentPlanningContext(
                                    contextSnapshotId = null,
                                    observations = evidence.map { item ->
                                        AgentPlanningObservation(
                                            sourceId = item.evidenceId,
                                            content = item.description,
                                            trustLabel = if (item.verified) "verified" else "unverified",
                                        )
                                    },
                                    previousPlan = activePlan,
                                    completedStepIds = completedIds,
                                ),
                            )
                            activePlan = proposal.steps
                            planStepCursor = 0
                            updatePlan(runId, activePlan)
                            updateStatus(runId, AgentRunStatus.PLANNING, evaluation.rationale)
                        }
                    }
                    continue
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

    private suspend fun persistRecoveryCheckpoint(
        runId: AgentRunId,
        request: AgentRunRequest,
        deadline: Long,
        completedSteps: Int,
        completedToolCalls: Int,
        modelTurnIndex: Int,
        history: List<ChatMessage>,
        pendingCalls: List<ChatModelEvent.ToolCall>,
        assistantText: String,
        safePoint: AgentRecoverySafePoint,
    ) {
        val recovery = recoveryStore ?: return
        val previous = recovery.checkpoint(runId)
        val now = clock().coerceAtLeast(previous?.updatedAtEpochMillis ?: 1L)
        val state = buildJsonObject {
            put("history", Json.encodeToJsonElement(ListSerializer(ChatMessage.serializer()), history))
            put("pendingToolCalls", Json.encodeToJsonElement(
                ListSerializer(RecoveryPendingToolCall.serializer()),
                pendingCalls.map { RecoveryPendingToolCall.from(it) },
            ))
            put("assistantText", assistantText)
        }
        val checkpoint = AgentRunRecoveryCheckpoint(
            runId = runId,
            request = request,
            checkpointVersion = (previous?.checkpointVersion ?: 0L) + 1L,
            createdAtEpochMillis = previous?.createdAtEpochMillis ?: now,
            updatedAtEpochMillis = now,
            deadlineEpochMillis = deadline,
            completedSteps = completedSteps,
            completedToolCalls = completedToolCalls,
            modelTurnIndex = modelTurnIndex,
            conversationStateSchema = RECOVERY_CONVERSATION_SCHEMA,
            conversationState = state,
            safePoint = safePoint,
        )
        check(recovery.saveCheckpoint(checkpoint, previous?.checkpointVersion)) {
            "Recovery checkpoint compare-and-set failed; execution stopped to prevent divergent runs"
        }
    }

    private fun emptyRecoveryState() = buildJsonObject {
        put("history", JsonArray(emptyList()))
        put("pendingToolCalls", JsonArray(emptyList()))
        put("assistantText", "")
    }

    private fun encodeToolResult(result: AgentToolResult): JsonObject = buildJsonObject {
        put("isError", result.isError)
        put("content", result.content)
        put("structuredContent", result.structuredContent)
        result.exitCode?.let { put("exitCode", it) }
        put("truncated", result.truncated)
        put("artifactIds", Json.encodeToJsonElement(ListSerializer(String.serializer()), result.artifactIds))
    }

    private fun decodeToolResult(value: JsonObject): AgentToolResult = AgentToolResult(
        isError = value["isError"]?.jsonPrimitive?.content == "true",
        content = value["content"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        structuredContent = value["structuredContent"]?.jsonObject ?: JsonObject(emptyMap()),
        exitCode = value["exitCode"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
        truncated = value["truncated"]?.jsonPrimitive?.content == "true",
        artifactIds = value["artifactIds"]?.let {
            Json.decodeFromJsonElement(ListSerializer(String.serializer()), it)
        } ?: emptyList(),
    )

    private fun toolResultMessage(
        runId: AgentRunId,
        call: ChatModelEvent.ToolCall,
        result: AgentToolResult,
    ) = ChatMessage(
        conversationId = ConversationId(runId.value),
        role = ChatMessageRole.TOOL,
        parts = listOf(ChatMessagePart.ToolResult(
            callId = call.callId,
            name = call.name,
            content = result.content,
            isError = result.isError,
        )),
        createdAtEpochMillis = clock().coerceAtLeast(1L),
    )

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

    private fun validateArguments(
        toolId: AgentToolId,
        args: JsonObject,
        schema: JsonObject,
    ) {
        val violations = try {
            schemaValidator.validate(args, schema)
        } catch (failure: AgentJsonSchemaException) {
            throw AgentExecutionException(
                failure.code,
                "Tool '" + toolId.value + "' schema validation failed: " + (failure.message ?: failure.code),
            )
        }
        if (violations.isNotEmpty()) {
            throw AgentExecutionException(
                "INVALID_TOOL_ARGUMENTS",
                "Tool '" + toolId.value + "' arguments are invalid: " + violations.joinToString("; "),
            )
        }
    }

    private fun AgentToolResult.bounded(maxOutputBytes: Long): AgentToolResult {
        val limit = maxOutputBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val structuredText = structuredContent.toString()
        val structuredBytes = if (structuredText.length > limit) limit + 1
            else structuredText.toByteArray(Charsets.UTF_8).size
        val contentBytes = content.toByteArray(Charsets.UTF_8)
        val artifactBytes = artifactIds.fold(0L) { total, artifactId ->
            (total + artifactId.toByteArray(Charsets.UTF_8).size + 4L).coerceAtMost(limit.toLong() + 1L)
        }
        val conservativeEstimate = structuredBytes.toLong() +
            contentBytes.size.toLong() * 6L +
            artifactBytes + 192L

        if (conservativeEstimate <= limit.toLong()) {
            val encodedSize = Json.encodeToString(AgentToolResult.serializer(), this)
                .toByteArray(Charsets.UTF_8).size
            if (encodedSize <= limit) return this
        }

        val reducedBase = copy(
            content = "",
            structuredContent = JsonObject(emptyMap()),
            artifactIds = emptyList(),
            truncated = true,
        )
        fun encodedSize(candidate: AgentToolResult): Int =
            Json.encodeToString(AgentToolResult.serializer(), candidate)
                .toByteArray(Charsets.UTF_8).size

        if (encodedSize(reducedBase) > limit) {
            throw AgentExecutionException(
                "TOOL_OUTPUT_BUDGET_TOO_SMALL",
                "Tool output budget cannot contain the minimum result envelope",
            )
        }

        var low = 0
        var high = contentBytes.size
        var best = reducedBase
        while (low <= high) {
            val middle = low + (high - low) / 2
            val candidate = reducedBase.copy(content = utf8Prefix(contentBytes, middle))
            if (encodedSize(candidate) <= limit) {
                best = candidate
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return best
    }

    private fun utf8Prefix(bytes: ByteArray, maxBytes: Int): String {
        var end = maxBytes.coerceIn(0, bytes.size)
        while (end > 0) {
            try {
                return Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, end))
                    .toString()
            } catch (_: java.nio.charset.CharacterCodingException) {
                end--
            }
        }
        return ""
    }

    /**
     * Requests shutdown and suspends until every child run has completed its cancellation path.
     * Callers must await this before releasing stores used by run-finalization and recovery.
     */
    suspend fun closeAndJoin() {
        close()
        termination.await()
    }

    /** Registers cleanup after child runs and concurrent start operations have fully terminated. */
    fun invokeOnTermination(handler: () -> Unit) {
        termination.invokeOnCompletion { handler() }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            jobs.values.forEach { it.cancel() }
            approvals.values.forEach { it.deferred.cancel() }
            runtimeJob.cancel()
        }
    }

    @kotlinx.serialization.Serializable
    private data class RecoveryPendingToolCall(
        val callId: String,
        val name: String,
        val arguments: JsonObject,
        val providerCallId: String? = null,
    ) {
        fun toEvent() = ChatModelEvent.ToolCall(callId, name, arguments, providerCallId)

        companion object {
            fun from(event: ChatModelEvent.ToolCall) = RecoveryPendingToolCall(
                event.callId, event.name, event.arguments, event.providerCallId,
            )
        }
    }

    private data class ApprovalWaiter(
        val runId: AgentRunId,
        val invocationDigest: String,
        val deferred: CompletableDeferred<Boolean>,
    )

    private class RunControl {
        @Volatile var paused: Boolean = false
        @Volatile var cancelled: Boolean = false
        @Volatile var resumeSignal: CompletableDeferred<Unit> = CompletableDeferred()
    }

    private class AgentModelException(val failure: AgentFailure) : RuntimeException(failure.message)

    private companion object {
        const val RECOVERY_CONVERSATION_SCHEMA = "zerostudio.agent.conversation.v1"
    }
    private class AgentExecutionException(val code: String, message: String) : RuntimeException(message)
}
