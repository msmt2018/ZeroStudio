package com.zerostudio.idea.terminal.terminal;

import junit.framework.TestCase;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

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
    public void testConcurrentExitAndReaderEofDispatchExactlyOnce() throws Exception {
        for (int iteration = 0; iteration < 100; iteration++) {
            TerminalProcessExitGate gate = new TerminalProcessExitGate();
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger dispatchCount = new AtomicInteger();

            Thread exitThread = new Thread(() -> {
                try {
                    start.await();
                    if (gate.requestExit(31) != null) dispatchCount.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, "TerminalProcessExitGateTest-exit");

            Thread eofThread = new Thread(() -> {
                try {
                    start.await();
                    if (gate.markInputReaderEof() != null) dispatchCount.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, "TerminalProcessExitGateTest-eof");

            exitThread.start();
            eofThread.start();
            start.countDown();
            exitThread.join(1000);
            eofThread.join(1000);

            assertFalse("Exit thread remained alive", exitThread.isAlive());
            assertFalse("EOF thread remained alive", eofThread.isAlive());
            assertEquals("Exit must be dispatched exactly once", 1, dispatchCount.get());
        }
    }

}
