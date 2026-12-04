/*
 *  ZeroStudio IDE - ide-debugger
 *
 *  The main JDWP client. Encapsulates a single connection to a JDWP server
 *  running inside a debug-variant application process.
 *
 *  Usage:
 *
 *    JdwpClient client = new JdwpClient();
 *    client.connect("127.0.0.1", 5005);
 *    client.sendCommand(...);
 *    client.registerEventListener(event -> { ... });
 *    client.close();
 *
 *  The client is thread-safe: it uses a single DataOutputStream guarded by
 *  a lock to send packets, and a dedicated reader thread for inbound
 *  packets.
 */

package com.zerostudio.debugger.jdwp;

import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// Note: this class is no longer `final` so unit tests can subclass it
// (see `FakeJdwpClient` in src/test). The class is still safe to extend
// because all the public methods are well-defined and there are no
// package-private fields that subclasses could clobber.
public class JdwpClient {

    private static final String TAG = "JdwpClient";
    private static final int HANDSHAKE_TIMEOUT_MS = 5_000;
    private static final byte[] HANDSHAKE_BYTES = "JDWP-Handshake".getBytes(StandardCharsets.US_ASCII);

    private final Object writeLock = new Object();
    private final AtomicInteger idAllocator = new AtomicInteger(1);
    private final ConcurrentHashMap<Integer, ReplyFuture> pending = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<EventListener> eventListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ConnectionListener> connectionListeners =
            new CopyOnWriteArrayList<>();

    private boolean reconnectable;
    private final AtomicBoolean sessionClosed = new AtomicBoolean(true);
    @Nullable private JdwpTransport transport;
    @Nullable private DataOutputStream out;
    @Nullable private JdwpPacketReader reader;
    @Nullable private String host;
    private int port;

    // Phase B6: auto-reconnect state.
    private boolean reconnectEnabled = false;
    private long reconnectInitialDelayMs = 250L;
    private long reconnectMaxDelayMs = 5_000L;
    private int reconnectAttempts = 0;
    @Nullable private ScheduledFuture<?> reconnectTask;
    @Nullable private ScheduledExecutorService reconnectExecutor;

    /**
     * Open a TCP connection to the JDWP server and perform the handshake.
     */
    public void connect(@NonNull String host, int port) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), HANDSHAKE_TIMEOUT_MS);
        s.setTcpNoDelay(true);
        connectInternal(JdwpTransport.fromSocket(s), s, host, port);
    }

    /**
     * Use a Socket that has already been connected by an external layer.
     * Ownership transfers to this client: the socket is closed if the
     * handshake fails or when this client disconnects.
     *
     * <p>This is the integration point between the new connection layer
     * (sub-project 1) and the existing JDWP client. The host/port params
     * are used only for logging and {@link #host()}/{@link #port()}
     * accessors; pass empty/0 if unknown.
     *
     * <p>{@code setTcpNoDelay} is best-effort. Non-Socket Android transports
     * should use the {@link JdwpTransport} overload instead.
     */
    public void connect(@NonNull Socket socket, @Nullable String host, int port)
            throws IOException {
        try {
            socket.setTcpNoDelay(true);
        } catch (Throwable t) {
            // LocalSocket / test fakes may not support TcpNoDelay. Not fatal
            // for JDWP correctness — the protocol uses length-prefixed
            // framing so Nagle batching does not break anything.
            Log.d(TAG, "setTcpNoDelay not supported by socket: " + t.getMessage());
        }
        connectInternal(JdwpTransport.fromSocket(socket), socket,
                host == null ? "" : host, port, true);
    }

    /**
     * Connect over any ordered bidirectional byte stream. This is the entry
     * point for Android LocalSocket, root process pipes and transferred FDs.
     * The JDWP engine owns the transport after this call.
     */
    public void connect(@NonNull JdwpTransport transport, @Nullable String host, int port)
            throws IOException {
        connectInternal(transport, null, host == null ? "" : host, port, true);
    }

    /**
     * Adopt a transport after the connection provider has already completed
     * the JDWP handshake and VM.Version probe. This compatibility bridge keeps
     * exactly one reader/writer owner on the stream while the next migration
     * moves initial negotiation fully into the engine.
     */
    public void connectPreHandshaken(@NonNull JdwpTransport transport) throws IOException {
        connectInternal(transport, null, "", 0, false);
    }

    private void connectInternal(
            @NonNull JdwpTransport transport,
            @Nullable Socket socket,
            @NonNull String host,
            int port) throws IOException {
        connectInternal(transport, socket, host, port, true);
    }

    private void connectInternal(
            @NonNull JdwpTransport transport,
            @Nullable Socket socket,
            @NonNull String host,
            int port,
            boolean performHandshake) throws IOException {
        if (!transport.isOpen()) throw new IOException("JDWP transport is already closed");
        if (performHandshake) {
            try {
                performHandshake(transport);
            } catch (IOException e) {
                try { transport.close(); } catch (IOException ignored) { }
                throw e;
            }
        }
        this.reconnectable = socket != null;
        this.transport = transport;
        sessionClosed.set(false);
        this.host = host;
        this.port = port;
        this.out = new DataOutputStream(new BufferedOutputStream(transport.outputStream()));
        this.reader = new JdwpReaderImpl(transport);
        reader.start();
        notifyConnected();
    }

    private void performHandshake(@NonNull JdwpTransport transport) throws IOException {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<IOException> failure = new AtomicReference<>();
        Thread handshake = new Thread(() -> {
            try {
                OutputStream output = transport.outputStream();
                InputStream input = transport.inputStream();
                output.write(HANDSHAKE_BYTES);
                output.flush();
                byte[] expected = new byte[HANDSHAKE_BYTES.length];
                int read = 0;
                while (read < expected.length) {
                    int n = input.read(expected, read, expected.length - read);
                    if (n < 0) throw new IOException("EOF during handshake");
                    read += n;
                }
                for (int i = 0; i < HANDSHAKE_BYTES.length; i++) {
                    if (expected[i] != HANDSHAKE_BYTES[i]) {
                        throw new IOException("Bad handshake response");
                    }
                }
            } catch (IOException e) {
                failure.set(e);
            } finally {
                completed.countDown();
            }
        }, "jdwp-handshake");
        handshake.setDaemon(true);
        handshake.start();

        try {
            if (!completed.await(HANDSHAKE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                try { transport.close(); } catch (IOException ignored) { }
                handshake.interrupt();
                throw new SocketTimeoutException(
                        "JDWP handshake timed out after " + HANDSHAKE_TIMEOUT_MS + " ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            try { transport.close(); } catch (IOException ignored) { }
            throw new IOException("Interrupted during JDWP handshake", e);
        }
        IOException error = failure.get();
        if (error != null) throw error;
    }

    /**
     * Send a command and block until the reply arrives.
     *
     * @param commandSet the command set
     * @param command the command
     * @param data the command payload
     * @return the reply packet (with the 2-byte error code stripped)
     */
    @NonNull
    public JdwpPacket sendCommand(byte commandSet, byte command, @NonNull byte[] data)
            throws IOException {
        return sendCommand(commandSet, command, data, 5_000L);
    }

    /**
     * PR-D5: bounded variant for heartbeat / time-sensitive callers.
     * Returns the reply packet (with the 2-byte error code stripped) on success;
     * throws IOException on timeout or transport failure.
     */
    @NonNull
    public JdwpPacket sendCommand(byte commandSet, byte command, @NonNull byte[] data,
                                   long timeoutMs) throws IOException {
        int id = idAllocator.incrementAndGet();
        JdwpPacket p = new JdwpPacket.Builder()
                .id(id)
                .commandSet(commandSet)
                .command(command)
                .data(data)
                .build();
        ReplyFuture future = new ReplyFuture();
        pending.put(id, future);
        try {
            writePacket(p);
            return future.await(timeoutMs);
        } finally {
            pending.remove(id);
        }
    }

    /**
     * Send a command asynchronously. Replies are dropped (the IDE only ever
     * issues fire-and-forget commands for things like clearing events).
     */
    public void sendCommandNoReply(byte commandSet, byte command, @NonNull byte[] data) {
        int id = idAllocator.incrementAndGet();
        JdwpPacket p = new JdwpPacket.Builder()
                .id(id)
                .commandSet(commandSet)
                .command(command)
                .data(data)
                .build();
        try {
            writePacket(p);
        } catch (IOException e) {
            Log.w(TAG, "sendCommandNoReply failed", e);
        }
    }

    private void writePacket(@NonNull JdwpPacket p) throws IOException {
        DataOutputStream o = out;
        if (o == null) {
            throw new IOException("Not connected");
        }
        synchronized (writeLock) {
            JdwpPacketCodec.writeTo(o, p);
        }
    }

    /** Close the connection. */
    public void close() {
        cancelReconnect();
        if (!sessionClosed.compareAndSet(false, true)) return;
        try {
            if (reader != null) {
                reader.stop();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (transport != null) transport.close();
        } catch (IOException ignored) {
        }
        transport = null;
        out = null;
        reader = null;
        // Fail all pending futures.
        for (ReplyFuture f : pending.values()) {
            f.fail(new IOException("Connection closed"));
        }
        pending.clear();
        notifyDisconnected();
    }

    public boolean isConnected() {
        return transport != null && transport.isOpen();
    }

    @Nullable public String host() { return host; }
    public int port() { return port; }

    // ---- Phase B6: automatic reconnect ----

    /**
     * Phase B6: enable or disable automatic reconnection. When
     * enabled, a disconnect will schedule a background attempt to
     * reconnect to the same host/port. On success the registered
     * {@link ConnectionListener}s receive
     * {@link ConnectionListener#onReconnected()} so they can
     * re-issue event subscriptions.
     */
    public void setReconnectEnabled(boolean enabled) {
        this.reconnectEnabled = enabled;
        if (enabled) {
            ensureReconnectExecutor();
        } else {
            cancelReconnect();
        }
    }

    public boolean isReconnectEnabled() {
        return reconnectEnabled;
    }

    /**
     * Phase B6: configure the reconnect backoff. The first attempt
     * happens after {@code initialDelayMs}, doubling each failed
     * attempt up to {@code maxDelayMs}.
     */
    public void setReconnectBackoff(long initialDelayMs, long maxDelayMs) {
        this.reconnectInitialDelayMs = initialDelayMs;
        this.reconnectMaxDelayMs = maxDelayMs;
    }

    /**
     * Phase B6: how many reconnect attempts have happened so far.
     * Useful for tests and UI telemetry. Reset to 0 on a successful
     * connect.
     */
    public int reconnectAttempts() {
        return reconnectAttempts;
    }

    /**
     * Phase B6: install a custom executor. By default a daemon
     * single-threaded scheduled executor is created lazily. Tests
     * may pass in a single-threaded executor they can drive
     * manually.
     */
    public void setReconnectExecutor(@Nullable ScheduledExecutorService executor) {
        this.reconnectExecutor = executor;
    }

    private void ensureReconnectExecutor() {
        if (reconnectExecutor == null) {
            reconnectExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "JdwpClient-reconnect");
                t.setDaemon(true);
                return t;
            });
        }
    }

    private void cancelReconnect() {
        if (reconnectTask != null) {
            reconnectTask.cancel(false);
            reconnectTask = null;
        }
    }

    private void scheduleReconnect() {
        if (!reconnectEnabled || !reconnectable || host == null || host.isEmpty() || port <= 0) return;
        ensureReconnectExecutor();
        long delay = reconnectInitialDelayMs;
        for (int i = 0; i < reconnectAttempts && delay < reconnectMaxDelayMs; i++) {
            delay = Math.min(delay * 2, reconnectMaxDelayMs);
        }
        reconnectAttempts++;
        cancelReconnect();
        final String targetHost = host;
        final int targetPort = port;
        reconnectTask = reconnectExecutor.schedule(() -> {
            try {
                connect(targetHost, targetPort);
                reconnectAttempts = 0;
                notifyReconnected();
            } catch (IOException ex) {
                // Try again later.
                scheduleReconnect();
            }
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void notifyReconnected() {
        for (ConnectionListener l : connectionListeners) {
            try { l.onReconnected(); } catch (Throwable t) { Log.w(TAG, "listener", t); }
        }
    }

    /** Register a listener for events. */
    public void addEventListener(@NonNull EventListener listener) {
        eventListeners.addIfAbsent(listener);
    }

    public void removeEventListener(@NonNull EventListener listener) {
        eventListeners.remove(listener);
    }

    public void addConnectionListener(@NonNull ConnectionListener listener) {
        connectionListeners.addIfAbsent(listener);
    }

    public void removeConnectionListener(@NonNull ConnectionListener listener) {
        connectionListeners.remove(listener);
    }

    private void notifyConnected() {
        for (ConnectionListener l : connectionListeners) {
            try { l.onConnected(); } catch (Throwable t) { Log.w(TAG, "listener", t); }
        }
    }

    private void notifyDisconnected() {
        for (ConnectionListener l : connectionListeners) {
            try { l.onDisconnected(); } catch (Throwable t) { Log.w(TAG, "listener", t); }
        }
        if (reconnectEnabled) {
            scheduleReconnect();
        }
    }

    private void dispatchEvent(@NonNull JdwpPacket p) {
        for (EventListener l : eventListeners) {
            try {
                l.onEvent(p);
            } catch (Throwable t) {
                Log.w(TAG, "event listener failed", t);
            }
        }
    }

    private final class JdwpReaderImpl extends JdwpPacketReader {
        JdwpReaderImpl(@NonNull JdwpTransport transport) {
            super(transport, new JdwpPacketReader.Listener() {
                @Override
                public void onReply(@NonNull JdwpPacket packet) {
                    ReplyFuture f = pending.remove(packet.id);
                    if (f == null) {
                        Log.w(TAG, "Reply for unknown id " + packet.id);
                        return;
                    }
                    f.complete(packet);
                }

                @Override
                public void onEvent(@NonNull JdwpPacket packet) {
                    dispatchEvent(packet);
                }

                @Override
                public void onDisconnect() {
                    close();
                }
            });
        }
    }

    private static final class ReplyFuture {
        private JdwpPacket reply;
        private IOException failure;
        private boolean done;
        private final Object lock = new Object();

        void complete(JdwpPacket p) {
            synchronized (lock) {
                this.reply = p;
                this.done = true;
                lock.notifyAll();
            }
        }

        void fail(IOException e) {
            synchronized (lock) {
                this.failure = e;
                this.done = true;
                lock.notifyAll();
            }
        }

        JdwpPacket await() throws IOException {
            return await(5_000L);
        }

        /**
         * PR-D5: bounded await with caller-supplied timeout. Used by
         * heartbeat to fail fast on a dead connection.
         */
        JdwpPacket await(long timeoutMs) throws IOException {
            synchronized (lock) {
                long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
                while (!done) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        throw new IOException("Reply timeout");
                    }
                    try {
                        lock.wait(remaining);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", ie);
                    }
                }
                if (failure != null) throw failure;
                return reply;
            }
        }
    }

    /** Listener for events sent by the JDWP server. */
    public interface EventListener {
        void onEvent(@NonNull JdwpPacket packet);
    }

    /** Listener for connection state changes. */
    public interface ConnectionListener {
        void onConnected();
        void onDisconnected();

        /**
         * Phase B6: called after the client has automatically
         * reconnected to the JDWP server. The implementation should
         * re-issue event subscriptions (EventRequest.Set), install
         * breakpoints, etc. The default implementation is a no-op
         * for binary compatibility with existing listeners.
         */
        default void onReconnected() { }
    }
}
