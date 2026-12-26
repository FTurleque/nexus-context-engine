package com.nexus.index.scan;

import com.nexus.index.FileHasher;
import com.nexus.security.ProjectTextDecoder;
import com.nexus.security.ProjectTextDecoder.TextKind;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Ce que le scan retient d'un contenu, en une seule lecture par blocs : nature, hash et première ligne.
 *
 * <p>La lecture d'un binaire s'arrête au bloc qui porte son premier octet nul ; {@code sha256} est alors
 * vide.</p>
 *
 * @param firstLine première ligne, limitée à {@value #FIRST_LINE_BYTES} octets
 * @param readBytes octets effectivement lus
 */
record ScannedContent(TextKind kind, String sha256, String firstLine, long readBytes) {

    /** Borne d'une ligne d'interpréteur, celle du noyau Linux ; le reste de la ligne est ignoré. */
    static final int FIRST_LINE_BYTES = 256;

    static ScannedContent read(Path file, long maxBytes) throws IOException {
        ProjectTextDecoder.Classifier classifier = new ProjectTextDecoder.Classifier();
        byte[] head = new byte[FIRST_LINE_BYTES];
        long[] readBytes = {0L};
        String hash = FileHasher.sha256(file, maxBytes, (buffer, length) -> {
            if (readBytes[0] < FIRST_LINE_BYTES) {
                int kept = (int) readBytes[0];
                System.arraycopy(buffer, 0, head, kept, Math.min(length, FIRST_LINE_BYTES - kept));
            }
            readBytes[0] += length;
            classifier.accept(buffer, 0, length);
            return !classifier.isBinary();
        }).orElse("");
        TextKind kind = classifier.finish();
        String firstLine = kind == TextKind.BINARY
                ? ""
                : firstLine(Arrays.copyOf(head, (int) Math.min(readBytes[0], FIRST_LINE_BYTES)));
        return new ScannedContent(kind, hash, firstLine, readBytes[0]);
    }

    private static String firstLine(byte[] head) {
        return ProjectTextDecoder.decode(head).lines().findFirst().orElse("");
    }
}
