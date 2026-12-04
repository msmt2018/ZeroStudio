package com.zerostudio.debugger.jdwp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Verifies that the JDWP engine can own a non-Socket byte stream end to end. */
@RunWith(JUnit4.class)
public class JdwpClientTransportTest {
    private static final byte[] HANDSHAKE =
            "JDWP-Handshake".getBytes(StandardCharsets.US_ASCII);

    @Test
    public void connectsAndCorrelatesReplyOverPipedStreams() throws Exception {
        PipedInputStream clientInput = new PipedInputStream(64 * 1024);
        PipedOutputStream serverOutput = new PipedOutputStream(clientInput);
        PipedInputStream serverInput = new PipedInputStream(64 * 1024);
        PipedOutputStream clientOutput = new PipedOutputStream(serverInput);

        Closeable owner = () -> {
            try { clientInput.close(); } catch (IOException ignored) { }
            try { clientOutput.close(); } catch (IOException ignored) { }
            try { serverInput.close(); } catch (IOException ignored) { }
            try { serverOutput.close(); } catch (IOException ignored) { }
        };
        JdwpTransport transport =
                JdwpTransport.fromStreams(clientInput, clientOutput, owner);

        CountDownLatch serverFinished = new CountDownLatch(1);
        Throwable[] serverFailure = new Throwable[1];
        Thread server = new Thread(() -> {
            try {
                DataInputStream in = new DataInputStream(serverInput);
                DataOutputStream out = new DataOutputStream(serverOutput);

                byte[] greeting = new byte[HANDSHAKE.length];
                in.readFully(greeting);
                assertTrue(java.util.Arrays.equals(HANDSHAKE, greeting));
                out.write(HANDSHAKE);
                out.flush();

                byte[] header = new byte[11];
                in.readFully(header);
                int length = readInt(header, 0);
                int commandId = readInt(header, 4);
                assertEquals(11, length);
                assertEquals(0, header[8] & 0xff);
                assertEquals(1, header[9] & 0xff); // VirtualMachine command set
                assertEquals(1, header[10] & 0xff); // Version command

                // A reply packet has the same 11-byte header shape and a
                // two-byte zero error code. Build it independently of the
                // production packet encoder.
                byte[] reply = new byte[11];
                writeInt(reply, 0, reply.length);
                writeInt(reply, 4, commandId);
                reply[8] = (byte) 0x80;
                reply[9] = 0;
                reply[10] = 0;
                out.write(reply);
                out.flush();
            } catch (Throwable t) {
                serverFailure[0] = t;
            } finally {
                serverFinished.countDown();
            }
        }, "jdwp-piped-test-server");
        server.setDaemon(true);
        server.start();

        JdwpClient client = new JdwpClient();
        try {
            client.connect(transport, "piped-test", 0);
            JdwpPacket response =
                    client.sendCommand((byte) 1, (byte) 1, new byte[0], 2_000L);
            assertTrue(response.isReply());
            assertEquals(0, response.errorCode());
            assertEquals(0, response.data.length);
            assertTrue(serverFinished.await(2, TimeUnit.SECONDS));
            if (serverFailure[0] != null) {
                throw new AssertionError("fake JDWP server failed", serverFailure[0]);
            }
        } finally {
            client.close();
        }
    }

    @Test
    public void adoptsPreNegotiatedStreamWithoutSendingAnotherHandshake() throws Exception {
        PipedInputStream clientInput = new PipedInputStream(64 * 1024);
        PipedOutputStream serverOutput = new PipedOutputStream(clientInput);
        PipedInputStream serverInput = new PipedInputStream(64 * 1024);
        PipedOutputStream clientOutput = new PipedOutputStream(serverInput);
        Closeable owner = () -> {
            try { clientInput.close(); } catch (IOException ignored) { }
            try { clientOutput.close(); } catch (IOException ignored) { }
            try { serverInput.close(); } catch (IOException ignored) { }
            try { serverOutput.close(); } catch (IOException ignored) { }
        };
        JdwpTransport transport =
                JdwpTransport.fromStreams(clientInput, clientOutput, owner);

        CountDownLatch serverFinished = new CountDownLatch(1);
        Throwable[] serverFailure = new Throwable[1];
        Thread server = new Thread(() -> {
            try {
                DataInputStream in = new DataInputStream(serverInput);
                DataOutputStream out = new DataOutputStream(serverOutput);
                byte[] header = new byte[11];
                in.readFully(header);
                assertEquals(11, readInt(header, 0));
                int commandId = readInt(header, 4);
                assertEquals(1, header[9] & 0xff);
                assertEquals(2, header[10] & 0xff);

                byte[] reply = new byte[11];
                writeInt(reply, 0, reply.length);
                writeInt(reply, 4, commandId);
                reply[8] = (byte) 0x80;
                out.write(reply);
                out.flush();
            } catch (Throwable t) {
                serverFailure[0] = t;
            } finally {
                serverFinished.countDown();
            }
        }, "jdwp-pre-negotiated-test-server");
        server.setDaemon(true);
        server.start();

        JdwpClient client = new JdwpClient();
        try {
            client.connectPreHandshaken(transport);
            JdwpPacket response =
                    client.sendCommand((byte) 1, (byte) 2, new byte[0], 2_000L);
            assertTrue(response.isReply());
            assertEquals(0, response.errorCode());
            assertTrue(serverFinished.await(2, TimeUnit.SECONDS));
            if (serverFailure[0] != null) {
                throw new AssertionError("fake JDWP server failed", serverFailure[0]);
            }
        } finally {
            client.close();
        }
    }

    private static int readInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xff) << 24)
                | ((bytes[offset + 1] & 0xff) << 16)
                | ((bytes[offset + 2] & 0xff) << 8)
                | (bytes[offset + 3] & 0xff);
    }

    private static void writeInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value >>> 24);
        bytes[offset + 1] = (byte) (value >>> 16);
        bytes[offset + 2] = (byte) (value >>> 8);
        bytes[offset + 3] = (byte) value;
    }
}
