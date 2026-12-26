package com.nexus.index;

import com.nexus.security.ProjectFileLimits;
import com.nexus.security.SafeFileIO;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

public final class FileHasher {

    private static final int BUFFER_SIZE = 16 * 1024;

    private FileHasher() {
    }

    public static String sha256(Path file) throws IOException {
        return sha256(file, ProjectFileLimits.configuredMaxFileSize());
    }

    public static String sha256(Path file, long maxBytes) throws IOException {
        return sha256(file, maxBytes, (buffer, length) -> true).orElseThrow();
    }

    /**
     * Hash SHA-256 d'un fichier dont chaque bloc lu est aussi présenté à {@code observer}, en une seule
     * lecture.
     *
     * @return le hash, ou vide si {@code observer} a arrêté la lecture avant la fin
     */
    public static Optional<String> sha256(Path file, long maxBytes, BlockObserver observer) throws IOException {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be greater than zero");
        }
        Objects.requireNonNull(observer, "observer");
        MessageDigest digest = sha256Digest();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0L;
        try (InputStream input = SafeFileIO.newInputStreamNoFollow(file, maxBytes)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > maxBytes) {
                    throw new IOException(
                            "Fichier trop volumineux au moment du hash : " + file
                                    + " (maximum " + maxBytes + " octets)");
                }
                digest.update(buffer, 0, read);
                if (!observer.accept(buffer, read)) {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(HexFormat.of().formatHex(digest.digest()));
    }

    /** Bloc lu d'un fichier : les {@code length} premiers octets de {@code buffer}, réutilisé ensuite. */
    @FunctionalInterface
    public interface BlockObserver {

        /** Retourne {@code false} pour arrêter la lecture après ce bloc. */
        boolean accept(byte[] buffer, int length) throws IOException;
    }

    public static String sha256(byte[] content) {
        Objects.requireNonNull(content, "content");
        MessageDigest digest = sha256Digest();
        digest.update(content);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 n'est pas disponible dans le runtime Java", exception);
        }
    }
}
