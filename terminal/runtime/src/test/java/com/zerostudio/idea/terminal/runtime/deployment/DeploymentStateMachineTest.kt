package com.zerostudio.idea.terminal.runtime.deployment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeploymentStateMachineTest {
    @Test
    fun duplicateBeginReturnsExistingTaskInsteadOfStartingAnother() {
        val machine = DeploymentStateMachine()
        val first = machine.begin("task-1") as DeploymentStartResult.Started
        val second = machine.begin("task-2")

        assertEquals("task-1", first.snapshot.taskId)
        assertTrue(second is DeploymentStartResult.AlreadyRunning)
        assertEquals("task-1", (second as DeploymentStartResult.AlreadyRunning).snapshot.taskId)
    }

    @Test
    fun interruptedActiveTaskCanResumeWithSameIdentityAndFreshPreparationPhase() {
        var now = 100L
        val machine = DeploymentStateMachine(clock = { now })
        val started = (machine.begin("task-resume") as DeploymentStartResult.Started).snapshot
        machine.transition("task-resume", DeploymentPhase.DOWNLOADING_ROOTFS, "Downloading")
        now = 200L

        val resumed = machine.resume("task-resume")

        assertEquals("task-resume", resumed.taskId)
        assertEquals(DeploymentPhase.PREPARING, resumed.phase)
        assertEquals("Resuming interrupted deployment", resumed.message)
        assertNull(resumed.progress)
        assertEquals(started.startedAtEpochMillis, resumed.startedAtEpochMillis)
        assertTrue(resumed.revision > started.revision)
        assertEquals(200L, resumed.updatedAtEpochMillis)
    }

    @Test
    fun terminalDeploymentCannotBeResumed() {
        val machine = DeploymentStateMachine()
        machine.begin("task-terminal")
        machine.complete("task-terminal")

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            machine.resume("task-terminal")
        }
    }

    @Test
    fun progressDoesNotInventPercentageWhenTotalIsUnknown() {
        val progress = DeploymentProgress(completedBytes = 4096L, totalBytes = null)

        assertNull(progress.percentage)
    }

    @Test
    fun byteProgressProducesPercentageFromActualByteCounts() {
        val progress = DeploymentProgress(completedBytes = 25L, totalBytes = 100L)

        assertEquals(25, progress.percentage)
    }

    @Test
    fun completedTaskCanBeResetAndStartedAgain() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")
        machine.transition("task-1", DeploymentPhase.DOWNLOADING_ROOTFS, "Downloading")
        machine.complete("task-1")

        assertEquals(DeploymentPhase.COMPLETED, machine.snapshot.value.phase)
        machine.reset()
        val next = machine.begin("task-2") as DeploymentStartResult.Started

        assertEquals("task-2", next.snapshot.taskId)
        assertEquals(DeploymentPhase.PREPARING, next.snapshot.phase)
    }

    @Test
    fun failedTaskRetainsErrorDetails() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")
        val failed = machine.fail("task-1", "ROOTFS_INSTALL_FAILED", "Install failed")

        assertEquals(DeploymentPhase.FAILED, failed.phase)
        assertEquals("ROOTFS_INSTALL_FAILED", failed.errorCode)
        assertEquals("Install failed", failed.errorMessage)
        assertNotNull(failed.startedAtEpochMillis)
    }

    @Test
    fun transitionCannotSkipRequiredDeploymentStages() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            machine.transition("task-1", DeploymentPhase.EXTRACTING_ROOTFS, "Skip download")
        }
    }

    @Test
    fun completedPhaseCannotBeEnteredThroughGenericTransition() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            machine.transition("task-1", DeploymentPhase.COMPLETED, "Premature completion")
        }
    }

    @Test
    fun completeDeploymentFollowsTheFullLegalPhaseGraph() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")
        machine.transition("task-1", DeploymentPhase.PREPARING, "Prepared")
        machine.transition("task-1", DeploymentPhase.DOWNLOADING_ROOTFS, "Downloaded")
        machine.transition("task-1", DeploymentPhase.DOWNLOADING_CHECKSUM, "Downloaded SHA256SUMS")
        machine.transition("task-1", DeploymentPhase.VERIFYING_ARCHIVE, "Verified archive")
        machine.transition("task-1", DeploymentPhase.EXTRACTING_ROOTFS, "Extracted")
        machine.transition("task-1", DeploymentPhase.INSTALLING_ROOTFS, "Installing")
        machine.transition("task-1", DeploymentPhase.INITIALIZING_ENVIRONMENT, "Initialized")
        machine.transition("task-1", DeploymentPhase.VERIFYING_ROOTFS, "Verified rootfs")
        machine.transition("task-1", DeploymentPhase.REGISTERING_ROOTFS, "Registering")

        assertEquals(DeploymentPhase.COMPLETED, machine.complete("task-1").phase)
    }

    @Test
    fun staleCachedArchiveCanBeRefreshedDuringVerification() {
        val machine = DeploymentStateMachine()
        machine.begin("task-refresh")
        machine.transition("task-refresh", DeploymentPhase.DOWNLOADING_ROOTFS, "Archive downloaded")
        machine.transition("task-refresh", DeploymentPhase.DOWNLOADING_CHECKSUM, "Checksum downloaded")
        machine.transition("task-refresh", DeploymentPhase.VERIFYING_ARCHIVE, "Cached archive digest mismatch")
        machine.transition("task-refresh", DeploymentPhase.DOWNLOADING_ROOTFS, "Refreshing cached archive")
        machine.transition("task-refresh", DeploymentPhase.VERIFYING_ARCHIVE, "Refreshed archive verified")
        machine.transition("task-refresh", DeploymentPhase.EXTRACTING_ROOTFS, "Extracting")
        assertEquals(DeploymentPhase.EXTRACTING_ROOTFS, machine.snapshot.value.phase)
    }

    @Test
    fun canRecoverAlreadyInitializedRootfsWithoutEnteringDownloadStages() {
        val machine = DeploymentStateMachine()
        machine.begin("task-recovery")
        machine.transition("task-recovery", DeploymentPhase.VERIFYING_ROOTFS, "Verifying existing Rootfs")
        machine.transition("task-recovery", DeploymentPhase.REGISTERING_ROOTFS, "Registering existing Rootfs")
        machine.complete("task-recovery")

        assertEquals(DeploymentPhase.COMPLETED, machine.snapshot.value.phase)
    }

    @Test
    fun checksumDownloadIsARequiredOptionalStageBeforeArchiveVerification() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")
        machine.transition("task-1", DeploymentPhase.DOWNLOADING_ROOTFS, "Archive downloaded")
        machine.transition("task-1", DeploymentPhase.DOWNLOADING_CHECKSUM, "Checksum file missing")
        machine.transition("task-1", DeploymentPhase.VERIFYING_ARCHIVE, "No checksum; continuing")
        assertEquals(DeploymentPhase.VERIFYING_ARCHIVE, machine.snapshot.value.phase)
    }

    @Test
    fun cancelledTaskIsTerminal() {
        val machine = DeploymentStateMachine()
        machine.begin("task-1")
        val cancelled = machine.cancel("task-1")

        assertEquals(DeploymentPhase.CANCELLED, cancelled.phase)
        assertFalse(cancelled.isActive)
        assertTrue(cancelled.isTerminal)
    }
}
