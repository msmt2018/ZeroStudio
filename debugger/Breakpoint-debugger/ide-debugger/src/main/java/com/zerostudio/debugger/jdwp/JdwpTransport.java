/*
 * ZeroStudio IDE - transport-neutral JDWP byte channel.
 *
 * A transport owns one ordered, bidirectional byte stream. It does not know
 * about JDWP handshakes, packets, commands, replies, or VM events.
 */
package com.zerostudio.debugger.jdwp;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** A single-owner, bidirectional byte stream used by the JDWP engine. */
public final class JdwpTransport implements Closeable {
    private final InputStream input;
    private final OutputStream output;
    private final Closeable closeable;
    @Nullable private final Socket socket;
    private final AtomicBoolean open = new AtomicBoolean(true);

    private JdwpTransport(
            @NonNull InputStream input,
            @NonNull OutputStream output,
            @NonNull Closeable closeable,
            @Nullable Socket socket) {
        this.input = Objects.requireNonNull(input, "input");
        this.output = Objects.requireNonNull(output, "output");
        this.closeable = Objects.requireNonNull(closeable, "closeable");
        this.socket = socket;
    }

    /** Wrap an already-connected TCP or Unix-domain Socket. */
    @NonNull
    public static JdwpTransport fromSocket(@NonNull Socket socket) throws IOException {
        Objects.requireNonNull(socket, "socket");
        return new JdwpTransport(
                socket.getInputStream(), socket.getOutputStream(), socket, socket);
    }

    /** Internal compatibility helper for APIs whose constructors cannot throw IOException. */
    @NonNull
    static JdwpTransport fromSocketUnchecked(@NonNull Socket socket) {
        try {
            return fromSocket(socket);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to obtain JDWP socket streams", e);
        }
    }

    /**
     * Wrap a non-Socket channel such as Android LocalSocket, a root process
     * pipe, or an explicitly transferred file descriptor.
     *
     * The supplied closeable must close both streams and release the underlying
     * descriptor/process. The JDWP engine becomes the sole reader/writer owner.
     */
    @NonNull
    public static JdwpTransport fromStreams(
            @NonNull InputStream input,
            @NonNull OutputStream output,
            @NonNull Closeable closeable) {
        return new JdwpTransport(input, output, closeable, null);
    }

    @NonNull public InputStream inputStream() { return input; }
    @NonNull public OutputStream outputStream() { return output; }

    public boolean isOpen() {
        return open.get() && (socket == null || !socket.isClosed());
    }

    @Override
    public void close() throws IOException {
        if (open.compareAndSet(true, false)) {
            closeable.close();
        }
    }
}
