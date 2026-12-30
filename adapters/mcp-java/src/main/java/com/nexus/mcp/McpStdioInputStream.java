package com.nexus.mcp;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Entrée STDIO MCP bornée par trame JSON-RPC (une trame par ligne).
 *
 * <p>La borne est réinitialisée après chaque LF : un serveur longue durée peut
 * traiter un nombre arbitraire de petites requêtes sans transformer la limite
 * anti-DoS en plafond cumulatif de session.</p>
 */
final class McpStdioInputStream extends FilterInputStream {

    static final int DEFAULT_MAX_FRAME_BYTES = 1024 * 1024;

    private static final System.Logger LOGGER = System.getLogger(McpStdioInputStream.class.getName());

    private final int maxFrameBytes;
    private final Predicate<byte[]> acceptedFrame;
    private final Runnable onTerminal;
    private final AtomicBoolean terminalSignalled = new AtomicBoolean();
    private byte[] frame = new byte[0];
    private int position;

    McpStdioInputStream(
            InputStream delegate, int maxFrameBytes, Predicate<byte[]> acceptedFrame, Runnable onTerminal) {
        super(Objects.requireNonNull(delegate, "delegate"));
        if (maxFrameBytes <= 0) {
            throw new IllegalArgumentException("maxFrameBytes must be greater than zero");
        }
        this.maxFrameBytes = maxFrameBytes;
        this.acceptedFrame = Objects.requireNonNull(acceptedFrame, "acceptedFrame");
        this.onTerminal = Objects.requireNonNull(onTerminal, "onTerminal");
    }

    @Override
    public int read() throws IOException {
        return loadFrame() ? frame[position++] & 0xff : -1;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) {
            return 0;
        }
        if (!loadFrame()) {
            return -1;
        }
        int read = Math.min(length, frame.length - position);
        System.arraycopy(frame, position, buffer, offset, read);
        position += read;
        return read;
    }

    /** Octets de la trame courante : lire au-delà peut bloquer jusqu'à la trame suivante. */
    @Override
    public int available() {
        return frame.length - position;
    }

    /** Garantit une trame acceptée à lire ; {@code false} à la fin de l'entrée. Tout échec signale la fin. */
    private boolean loadFrame() throws IOException {
        boolean completed = false;
        try {
            boolean loaded = loadAcceptedFrame();
            completed = true;
            return loaded;
        } finally {
            if (!completed) {
                signalTerminal();
            }
        }
    }

    private boolean loadAcceptedFrame() throws IOException {
        while (position == frame.length) {
            ByteArrayOutputStream next = new ByteArrayOutputStream();
            int value = super.read();
            if (value == -1) {
                signalTerminal();
                return false;
            }
            while (value != '\n' && value != -1) {
                if (next.size() == maxFrameBytes) {
                    String refusal = "Message MCP STDIO trop volumineux (maximum "
                            + maxFrameBytes + " octets par trame)";
                    LOGGER.log(System.Logger.Level.ERROR, refusal);
                    throw new IOException(refusal);
                }
                // Le SDK coupe aussi une ligne sur CR ; dans une trame JSON valide, un CR brut n'est qu'un blanc.
                next.write(value == '\r' ? ' ' : value);
                value = super.read();
            }
            if (acceptedFrame.test(next.toByteArray())) {
                next.write('\n');
                frame = next.toByteArray();
                position = 0;
            }
        }
        return true;
    }

    private void signalTerminal() {
        if (terminalSignalled.compareAndSet(false, true)) {
            onTerminal.run();
        }
    }
}
