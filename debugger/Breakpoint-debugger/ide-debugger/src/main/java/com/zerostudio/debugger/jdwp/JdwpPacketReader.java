/*
 * ZeroStudio IDE - JDWP packet reader.
 *
 * This is the only reader for a JDWP transport. It dispatches replies and
 * VM-originated command packets to the owning JdwpClient.
 */
package com.zerostudio.debugger.jdwp;

import android.util.Log;
import androidx.annotation.NonNull;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reads JDWP packets from one transport and dispatches them to its listener. */
public class JdwpPacketReader {
    private static final String TAG = "JdwpPacketReader";

    private final JdwpTransport transport;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread thread;

    /** Compatibility constructor for Socket-based callers. */
    public JdwpPacketReader(@NonNull Socket socket, @NonNull Listener listener)
            throws IOException {
        this(JdwpTransport.fromSocket(socket), listener);
    }

    public JdwpPacketReader(@NonNull JdwpTransport transport, @NonNull Listener listener) {
        this.transport = transport;
        this.listener = listener;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        thread = new Thread(this::loop, "jdwp-reader");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        if (!running.getAndSet(false)) return;
        if (thread != null) thread.interrupt();
        try {
            transport.close();
        } catch (IOException ignored) {
        }
    }

    private void loop() {
        try (DataInputStream in =
                     new DataInputStream(new BufferedInputStream(transport.inputStream()))) {
            while (running.get() && transport.isOpen()) {
                try {
                    JdwpPacket packet = JdwpPacketCodec.decode(in);
                    if (packet.isReply()) {
                        listener.onReply(packet);
                    } else {
                        listener.onEvent(packet);
                    }
                } catch (IOException ioe) {
                    if (running.get()) Log.w(TAG, "Read failed", ioe);
                    break;
                }
            }
        } catch (IOException e) {
            if (running.get()) Log.w(TAG, "Reader loop ended", e);
        } finally {
            running.set(false);
            listener.onDisconnect();
        }
    }

    /** Receiver for incoming packets. */
    public interface Listener {
        void onReply(@NonNull JdwpPacket packet);
        void onEvent(@NonNull JdwpPacket packet);
        void onDisconnect();
    }
}
