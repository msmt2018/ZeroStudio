package com.zerostudio.idea.terminal.runtime.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSessionStateMachineTest {
    @Test
    fun sessionMustFollowTheLegalStartupSequence() {
        var now = 100L
        val machine = TerminalSessionStateMachine { now++ }

        val created = machine.begin("session-1", "ubuntu-noble")
        assertEquals(TerminalSessionPhase.CREATED, created.phase)
        assertEquals(1L, created.revision)

        assertThrows(IllegalArgumentException::class.java) {
            machine.transition("session-1", TerminalSessionPhase.RUNNING, "skip PTY startup")
        }

        machine.transition("session-1", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.transition("session-1", TerminalSessionPhase.PREPARING_RUNTIME, "Prepare runtime")
        machine.transition("session-1", TerminalSessionPhase.STARTING_PTY, "Create PTY")
        val running = machine.attachProcess("session-1", 123, 123)

        assertEquals(TerminalSessionPhase.RUNNING, running.phase)
        assertEquals(123, running.processId)
        assertEquals(123, running.processGroupId)
        assertTrue(running.isActive)
    }

    @Test
    fun stopMustFinishBeforeTheSessionBecomesTerminal() {
        val machine = TerminalSessionStateMachine()
        machine.begin("session-2", "debian-bookworm")
        machine.transition("session-2", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.transition("session-2", TerminalSessionPhase.PREPARING_RUNTIME, "Prepare runtime")
        machine.transition("session-2", TerminalSessionPhase.STARTING_PTY, "Create PTY")
        machine.attachProcess("session-2", 456, 456)

        machine.transition("session-2", TerminalSessionPhase.STOPPING, "Terminate process group")
        val stopped = machine.markTerminated("session-2", 0)

        assertEquals(TerminalSessionPhase.TERMINATED, stopped.phase)
        assertEquals(0, stopped.exitCode)
        assertFalse(stopped.isActive)
        assertTrue(stopped.isTerminal)
    }

    @Test
    fun processLossMustNotLeaveSessionRunning() {
        val machine = TerminalSessionStateMachine()
        machine.begin("session-3", "ubuntu-noble")
        machine.transition("session-3", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.transition("session-3", TerminalSessionPhase.PREPARING_RUNTIME, "Prepare runtime")
        machine.transition("session-3", TerminalSessionPhase.STARTING_PTY, "Create PTY")
        machine.attachProcess("session-3", 789, 789)

        val orphaned = machine.markOrphaned("session-3")

        assertEquals(TerminalSessionPhase.ORPHANED, orphaned.phase)
        assertEquals("SESSION_PROCESS_LOST", orphaned.errorCode)
        assertFalse(orphaned.isActive)
    }

    @Test
    fun terminalSessionCannotBeReactivatedByLateCallbacks() {
        val machine = TerminalSessionStateMachine()
        machine.begin("session-4", "ubuntu-noble")
        machine.transition("session-4", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.fail("session-4", "ROOTFS_NOT_FOUND", "Rootfs missing")

        assertThrows(IllegalArgumentException::class.java) {
            machine.transition("session-4", TerminalSessionPhase.PREPARING_RUNTIME, "Late callback")
        }
    }

    @Test
    fun failedSessionRetainsFailureAndRecordsFinalProcessExit() {
        val machine = TerminalSessionStateMachine()
        machine.begin("session-failed", "ubuntu-noble")
        machine.transition("session-failed", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.transition("session-failed", TerminalSessionPhase.PREPARING_RUNTIME, "Prepare runtime")
        machine.transition("session-failed", TerminalSessionPhase.STARTING_PTY, "Create PTY")
        machine.attachProcess("session-failed", 654, 654)
        machine.fail("session-failed", "PTY_IO_ERROR", "PTY reader failed")

        val failed = machine.markTerminated("session-failed", -9, "PTY process exited after failure")

        assertEquals(TerminalSessionPhase.FAILED, failed.phase)
        assertEquals(-9, failed.exitCode)
        assertEquals("PTY_IO_ERROR", failed.errorCode)
        assertEquals("PTY reader failed", failed.errorMessage)
        assertTrue(failed.isTerminal)
    }

    @Test
    fun aNewSessionCanStartAfterThePreviousOneTerminates() {
        val machine = TerminalSessionStateMachine()
        machine.begin("session-5", "ubuntu-noble")
        machine.transition("session-5", TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquire Rootfs")
        machine.transition("session-5", TerminalSessionPhase.PREPARING_RUNTIME, "Prepare runtime")
        machine.transition("session-5", TerminalSessionPhase.STARTING_PTY, "Create PTY")
        machine.attachProcess("session-5", 321, 321)
        machine.transition("session-5", TerminalSessionPhase.STOPPING, "Stop")
        machine.markTerminated("session-5", 0)

        val next = machine.begin("session-6", "debian-bookworm")

        assertEquals("session-6", next.sessionId)
        assertEquals(2L, next.revision)
        assertEquals(TerminalSessionPhase.CREATED, next.phase)
    }
}
