package com.nexus.index.scan;

import com.nexus.index.FileHasher;
import com.nexus.security.ProjectTextDecoder;
import com.nexus.security.ProjectTextDecoder.TextKind;

import java.io.IOException;
import java.util.Arrays;

/**
 * Ce que le scan retient d'un contenu, en une seule lecture par blocs : nature, hash et première ligne.
 *
 * <p>La lecture d'un binaire s'arrête au bloc qui porte son premier octet nul ; {@code sha256} est alors
 * vide.</p>
 *
 * @param firstLine première ligne, limitée à {@value #FIRST_LINE_BYTES} octets
 */
record ScannedContent(TextKind kind, String sha256, String firstLine) {

    /** Borne d'une ligne d'interpréteur, celle du noyau Linux ; le reste de la ligne est ignoré. */
    static final int FIRST_LINE_BYTES = 256;

    /** Observe les blocs lus pour le SHA-256 et en tire la nature du contenu et sa première ligne. */
    static final class Observer implements FileHasher.BlockObserver {

        private final ProjectTextDecoder.Classifier classifier = new ProjectTextDecoder.Classifier();
        private final byte[] head = new byte[FIRST_LINE_BYTES];
        private final ProjectScanner.ReadDebit debit;
        private long readBytes;

        Observer(ProjectScanner.ReadDebit debit) {
            this.debit = debit;
        }

        @Override
        public boolean accept(byte[] buffer, int length) throws IOException {
            debit.consume(length);
            if (readBytes < FIRST_LINE_BYTES) {
                int kept = (int) readBytes;
                System.arraycopy(buffer, 0, head, kept, Math.min(length, FIRST_LINE_BYTES - kept));
            }
            readBytes += length;
            classifier.accept(buffer, 0, length);
            return !classifier.isBinary();
        }

        ScannedContent finish(String sha256) {
            TextKind kind = classifier.finish();
            String firstLine = kind == TextKind.BINARY
                    ? ""
                    : firstLine(Arrays.copyOf(head, (int) Math.min(readBytes, FIRST_LINE_BYTES)));
            return new ScannedContent(kind, sha256, firstLine);
        }
    }

    private static String firstLine(byte[] head) {
        return ProjectTextDecoder.decode(head).lines().findFirst().orElse("");
    }
}
