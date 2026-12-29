package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Owns the recovery lease while a runtime restores and executes one persisted run.
 *
 * The handler is invoked only after the checkpoint, invocation ledger, and installed tool
 * descriptor versions pass [AgentRunRecoveryPolicy]. A handler must keep this call suspended
 * for as long as it owns the recovered execution; returning releases the lease.
 */
fun interface AgentRunRecoveryHandler {
    suspend fun resume(
        checkpoint: AgentRunRecoveryCheckpoint,
        invocations: List<AgentToolInvocationRecoveryRecord>,
    )
}

enum class AgentRunRecoveryCoordinatorStatus {
    RESUMED,
    BLOCKED,
    MISSING_CHECKPOINT,
    LEASE_NOT_ACQUIRED,
    LEASE_LOST,
    HANDLER_FAILED,
}

data class AgentRunRecoveryCoordinatorResult(
    val runId: AgentRunId,
    val status: AgentRunRecoveryCoordinatorStatus,
    val assessment: AgentRunRecoveryAssessment? = null,
    val detail: String? = null,
)

/**
 * Coordinates exclusive, policy-checked recovery without coupling persistence to a concrete
 * database or to the runtime's execution loop.
 */
class AgentRunRecoveryCoordinator(
    private val recoveryStore: AgentRunRecoveryStore,
    private val tools: AgentToolRegistry,
    private val handler: AgentRunRecoveryHandler,
    private val clock: () -> Long = System::currentTimeMillis,
    private val leaseDurationMillis: Long = 60_000L,
    private val ownerId: String = UUID.randomUUID().toString(),
) {
    init {
        require(leaseDurationMillis > 0L)
        require(ownerId.isNotBlank())
    }

    suspend fun recover(runId: AgentRunId): AgentRunRecoveryCoordinatorResult {
        val initialCheckpoint = recoveryStore.checkpoint(runId)
            ?: return AgentRunRecoveryCoordinatorResult(
                runId = runId,
                status = AgentRunRecoveryCoordinatorStatus.MISSING_CHECKPOINT,
                detail = "No durable recovery checkpoint exists for this run",
            )

        val now = clock()
        require(now > 0L) { "Recovery clock must return a positive epoch timestamp" }
        val leaseUntil = Math.addExact(now, leaseDurationMillis)
        val claimed = recoveryStore.claimRecovery(
            runId = runId,
            ownerId = ownerId,
            nowEpochMillis = now,
            leaseUntilEpochMillis = leaseUntil,
        )
        if (!claimed) {
            return AgentRunRecoveryCoordinatorResult(
                runId = runId,
                status = AgentRunRecoveryCoordinatorStatus.LEASE_NOT_ACQUIRED,
                detail = "Another recovery worker owns an unexpired lease",
            )
        }

        try {
            val checkpoint = recoveryStore.checkpoint(runId)
                ?: return AgentRunRecoveryCoordinatorResult(
                    runId = runId,
                    status = AgentRunRecoveryCoordinatorStatus.MISSING_CHECKPOINT,
                    detail = "Checkpoint disappeared after the recovery lease was acquired",
                )
            if (checkpoint.checkpointVersion < initialCheckpoint.checkpointVersion) {
                return AgentRunRecoveryCoordinatorResult(
                    runId = runId,
                    status = AgentRunRecoveryCoordinatorStatus.BLOCKED,
                    assessment = AgentRunRecoveryAssessment(
                        disposition = AgentRunRecoveryDisposition.BLOCKED_INVALID_CHECKPOINT,
                        reason = "Checkpoint version moved backwards during recovery",
                    ),
                )
            }

            val ledger = recoveryStore.invocations(runId)
            val installedVersions = tools.descriptors().associate { descriptor ->
                descriptor.id to descriptor.version
            }
            val assessment = AgentRunRecoveryPolicy.assess(
                checkpoint = checkpoint,
                invocations = ledger,
                installedToolVersions = installedVersions,
                nowEpochMillis = clock(),
            )
            if (assessment.disposition != AgentRunRecoveryDisposition.RESUMABLE) {
                return AgentRunRecoveryCoordinatorResult(
                    runId = runId,
                    status = AgentRunRecoveryCoordinatorStatus.BLOCKED,
                    assessment = assessment,
                )
            }

            coroutineScope {
                val renewalInterval = (leaseDurationMillis / 3L).coerceAtLeast(1L)
                val renewalJob = launch {
                    while (true) {
                        delay(renewalInterval)
                        val renewalNow = clock()
                        val renewed = recoveryStore.renewRecovery(
                            runId = runId,
                            ownerId = ownerId,
                            nowEpochMillis = renewalNow,
                            leaseUntilEpochMillis = Math.addExact(renewalNow, leaseDurationMillis),
                        )
                        if (!renewed) {
                            throw RecoveryLeaseLostException(
                                "Recovery lease expired or was transferred to another worker",
                            )
                        }
                    }
                }
                try {
                    handler.resume(checkpoint, ledger)
                } finally {
                    renewalJob.cancelAndJoin()
                }
            }
            return AgentRunRecoveryCoordinatorResult(
                runId = runId,
                status = AgentRunRecoveryCoordinatorStatus.RESUMED,
                assessment = assessment,
            )
        } catch (leaseLost: RecoveryLeaseLostException) {
            return AgentRunRecoveryCoordinatorResult(
                runId = runId,
                status = AgentRunRecoveryCoordinatorStatus.LEASE_LOST,
                detail = leaseLost.message,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return AgentRunRecoveryCoordinatorResult(
                runId = runId,
                status = AgentRunRecoveryCoordinatorStatus.HANDLER_FAILED,
                detail = failure.message ?: failure::class.qualifiedName,
            )
        } finally {
            recoveryStore.releaseRecovery(runId, ownerId)
        }
    }
}

private class RecoveryLeaseLostException(message: String) : IllegalStateException(message)
