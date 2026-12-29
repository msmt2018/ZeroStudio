package com.zerostudio.idea.terminal.terminal;

import junit.framework.TestCase;

import java.util.concurrent.atomic.AtomicBoolean;

public class ByteQueueTest extends TestCase {

	private static void assertArrayEquals(byte[] expected, byte[] actual) {
		if (expected.length != actual.length) {
			fail("Difference array length");
		}
		for (int i = 0; i < expected.length; i++) {
			if (expected[i] != actual[i]) {
				fail("Inequals at index=" + i + ", expected=" + (int) expected[i] + ", actual=" + (int) actual[i]);
			}
		}
	}

	public void testCompleteWrites() throws Exception {
		ByteQueue q = new ByteQueue(10);
		assertTrue(q.write(new byte[]{1, 2, 3}, 0, 3));

		byte[] arr = new byte[10];
		assertEquals(3, q.read(arr, true));
		assertArrayEquals(new byte[]{1, 2, 3}, new byte[]{arr[0], arr[1], arr[2]});

		assertTrue(q.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}, 0, 10));
		assertEquals(10, q.read(arr, true));
		assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}, arr);
	}

	public void testQueueWraparound() throws Exception {
		ByteQueue q = new ByteQueue(10);

		byte[] origArray = new byte[]{1, 2, 3, 4, 5, 6};
		byte[] readArray = new byte[origArray.length];
		for (int i = 0; i < 20; i++) {
			q.write(origArray, 0, origArray.length);
			assertEquals(origArray.length, q.read(readArray, true));
			assertArrayEquals(origArray, readArray);
		}
	}

	public void testWriteNotesClosing() throws Exception {
		ByteQueue q = new ByteQueue(10);
		q.close();
		assertFalse(q.write(new byte[]{1, 2, 3}, 0, 3));
	}

	public void testReadNonBlocking() throws Exception {
		ByteQueue q = new ByteQueue(10);
		assertEquals(0, q.read(new byte[128], false));
	}

	public void testCloseWakesBlockedReader() throws Exception {
		ByteQueue queue = new ByteQueue(4);
		AtomicBoolean returned = new AtomicBoolean(false);
		Thread reader = new Thread(() -> {
			int result = queue.read(new byte[4], true);
			returned.set(result == -1);
		}, "ByteQueueTest-reader");
		reader.start();
		boolean waiting = awaitWaiting(reader);
		if (!waiting) queue.close();
		assertTrue(waiting);
		queue.close();
		reader.join(1000);
		assertFalse("Reader remained blocked after close", reader.isAlive());
		assertTrue(returned.get());
	}

	public void testCloseWakesBlockedWriter() throws Exception {
		ByteQueue queue = new ByteQueue(4);
		assertTrue(queue.write(new byte[]{1, 2, 3, 4}, 0, 4));
		AtomicBoolean returned = new AtomicBoolean(false);
		Thread writer = new Thread(() -> {
			returned.set(!queue.write(new byte[]{5}, 0, 1));
		}, "ByteQueueTest-writer");
		writer.start();
		boolean waiting = awaitWaiting(writer);
		if (!waiting) queue.close();
		assertTrue(waiting);
		queue.close();
		writer.join(1000);
		assertFalse("Writer remained blocked after close", writer.isAlive());
		assertTrue(returned.get());
	}

	public void testInterruptedReaderExits() throws Exception {
		ByteQueue queue = new ByteQueue(4);
		AtomicBoolean interrupted = new AtomicBoolean(false);
		Thread reader = new Thread(() -> {
			int result = queue.read(new byte[4], true);
			interrupted.set(result == -1 && Thread.currentThread().isInterrupted());
		}, "ByteQueueTest-interrupted-reader");
		reader.start();
		boolean waiting = awaitWaiting(reader);
		if (!waiting) queue.close();
		assertTrue(waiting);
		reader.interrupt();
		reader.join(1000);
		assertFalse("Interrupted reader remained blocked", reader.isAlive());
		assertTrue(interrupted.get());
	}

	public void testInterruptedWriterExitsAndRestoresInterrupt() throws Exception {
		ByteQueue queue = new ByteQueue(4);
		assertTrue(queue.write(new byte[]{1, 2, 3, 4}, 0, 4));
		AtomicBoolean interrupted = new AtomicBoolean(false);
		Thread writer = new Thread(() -> {
			boolean result = queue.write(new byte[]{5}, 0, 1);
			interrupted.set(!result && Thread.currentThread().isInterrupted());
		}, "ByteQueueTest-interrupted-writer");
		writer.start();
		boolean waiting = awaitWaiting(writer);
		if (!waiting) queue.close();
		assertTrue(waiting);
		writer.interrupt();
		writer.join(1000);
		assertFalse("Interrupted writer remained blocked", writer.isAlive());
		assertTrue(interrupted.get());
	}

	public void testCloseIsIdempotent() {
		ByteQueue queue = new ByteQueue(4);
		queue.close();
		queue.close();
		assertEquals(-1, queue.read(new byte[4], true));
		assertFalse(queue.write(new byte[]{1}, 0, 1));
	}

	private static boolean awaitWaiting(Thread thread) throws InterruptedException {
		long deadline = System.nanoTime() + 1_000_000_000L;
		while (System.nanoTime() < deadline) {
			if (thread.getState() == Thread.State.WAITING) return true;
			if (!thread.isAlive()) return false;
			Thread.sleep(1);
		}
		return false;
	}

}
