package com.zerostudio.idea.terminal.terminal;

import junit.framework.TestCase;

public final class TerminalProcessExitGateTest extends TestCase {

    public void testExitRequestedBeforeReaderEofDispatchesAfterEof() {
        TerminalProcessExitGate gate = new TerminalProcessExitGate();

        assertNull(gate.requestExit(23));
        assertEquals(Integer.valueOf(23), gate.markInputReaderEof());
    }

    public void testReaderEofBeforeExitDispatchesWhenExitArrives() {
        TerminalProcessExitGate gate = new TerminalProcessExitGate();

        assertNull(gate.markInputReaderEof());
        assertEquals(Integer.valueOf(17), gate.requestExit(17));
    }

    public void testDuplicateExitRequestsDispatchOnlyFirstStatus() {
        TerminalProcessExitGate gate = new TerminalProcessExitGate();

        assertNull(gate.requestExit(3));
        assertNull(gate.requestExit(4));
        assertEquals(Integer.valueOf(3), gate.markInputReaderEof());
        assertNull(gate.requestExit(5));
        assertNull(gate.markInputReaderEof());
    }

    public void testDuplicateReaderEofDoesNotDispatchTwice() {
        TerminalProcessExitGate gate = new TerminalProcessExitGate();

        assertNull(gate.markInputReaderEof());
        assertEquals(Integer.valueOf(9), gate.requestExit(9));
        assertNull(gate.markInputReaderEof());
    }

    public void testResetStartsNewSessionLifecycle() {
        TerminalProcessExitGate gate = new TerminalProcessExitGate();

        assertNull(gate.requestExit(1));
        assertEquals(Integer.valueOf(1), gate.markInputReaderEof());

        gate.reset();

        assertNull(gate.markInputReaderEof());
        assertEquals(Integer.valueOf(8), gate.requestExit(8));
    }
}
