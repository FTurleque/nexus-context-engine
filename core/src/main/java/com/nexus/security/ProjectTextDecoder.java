package com.nexus.security;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Seul endroit qui décide si un contenu de projet est du texte et avec quel encodage le lire (BE-0096).
 *
 * <p>La règle est fixe et ne dépend que des octets : marque UTF-16 en tête, sinon un octet nul rend le
 * contenu binaire, sinon UTF-8 strict, sinon ISO-8859-1, qui décode toute suite d'octets. Les marques
 * d'ordre d'octets sont retirées du texte.</p>
 */
public final class ProjectTextDecoder {

    /** Nature d'un contenu de projet. */
    public enum TextKind {
        UTF_8,
        UTF_16_BOM,
        ISO_8859_1,
        BINARY
    }

    private static final int UTF_16_MARK_BYTES = 2;
    private static final int UTF_8_MARK_BYTES = 3;

    private ProjectTextDecoder() {
    }

    public static TextKind classify(byte[] content) {
        Objects.requireNonNull(content, "content");
        Classifier classifier = new Classifier();
        classifier.accept(content, 0, content.length);
        return classifier.finish();
    }

    /**
     * Texte d'un contenu selon {@link #classify(byte[])}. Un contenu binaire est lu en UTF-8 avec des
     * caractères de remplacement : un appelant qui doit le refuser teste d'abord sa nature.
     */
    public static String decode(byte[] content) {
        return decode(content, classify(content));
    }

    /** Variante pour un appelant qui a déjà classé {@code content}. */
    public static String decode(byte[] content, TextKind kind) {
        Objects.requireNonNull(content, "content");
        return switch (Objects.requireNonNull(kind, "kind")) {
            case UTF_16_BOM -> new String(content, UTF_16_MARK_BYTES, content.length - UTF_16_MARK_BYTES,
                    (content[0] & 0xFF) == 0xFF ? StandardCharsets.UTF_16LE : StandardCharsets.UTF_16BE);
            case ISO_8859_1 -> {
                int start = utf8MarkLength(content);
                yield new String(content, start, content.length - start, StandardCharsets.ISO_8859_1);
            }
            case UTF_8, BINARY -> {
                int start = utf8MarkLength(content);
                yield new String(content, start, content.length - start, StandardCharsets.UTF_8);
            }
        };
    }

    private static int utf8MarkLength(byte[] content) {
        boolean marked = content.length >= UTF_8_MARK_BYTES
                && (content[0] & 0xFF) == 0xEF
                && (content[1] & 0xFF) == 0xBB
                && (content[2] & 0xFF) == 0xBF;
        return marked ? UTF_8_MARK_BYTES : 0;
    }

    /**
     * Classification au fil d'une lecture par blocs, à mémoire constante. Le résultat ne dépend pas du
     * découpage en blocs.
     */
    public static final class Classifier {

        private static final int BUFFER_SIZE = 8 * 1024;

        private final CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        private final ByteBuffer pending = ByteBuffer.allocate(BUFFER_SIZE);
        private final CharBuffer discarded = CharBuffer.allocate(BUFFER_SIZE);
        private int firstByte = -1;
        private int secondByte = -1;
        private boolean nullByte;
        private boolean malformedUtf8;

        public void accept(byte[] buffer, int offset, int length) {
            Objects.checkFromIndexSize(offset, length, buffer.length);
            int end = offset + length;
            for (int index = offset; index < end && !nullByte; index++) {
                nullByte = buffer[index] == 0;
            }
            for (int index = offset; index < end && secondByte < 0; index++) {
                if (firstByte < 0) {
                    firstByte = buffer[index] & 0xFF;
                } else {
                    secondByte = buffer[index] & 0xFF;
                }
            }
            for (int index = offset; index < end && !nullByte && !malformedUtf8; ) {
                int copied = Math.min(pending.remaining(), end - index);
                pending.put(buffer, index, copied);
                index += copied;
                checkUtf8(false);
            }
        }

        /** Vrai dès qu'un octet nul est lu dans un contenu sans marque UTF-16 : la suite ne change rien. */
        public boolean isBinary() {
            return nullByte && !hasUtf16Mark();
        }

        /** Nature du contenu reçu ; aucun appel à {@link #accept} ne doit suivre. */
        public TextKind finish() {
            if (hasUtf16Mark()) {
                return TextKind.UTF_16_BOM;
            }
            if (nullByte) {
                return TextKind.BINARY;
            }
            if (!malformedUtf8) {
                checkUtf8(true);
            }
            return malformedUtf8 ? TextKind.ISO_8859_1 : TextKind.UTF_8;
        }

        private boolean hasUtf16Mark() {
            return (firstByte == 0xFF && secondByte == 0xFE) || (firstByte == 0xFE && secondByte == 0xFF);
        }

        private void checkUtf8(boolean endOfInput) {
            pending.flip();
            CoderResult result;
            do {
                discarded.clear();
                result = utf8.decode(pending, discarded, endOfInput);
            } while (result.isOverflow());
            malformedUtf8 = result.isError();
            pending.compact();
        }
    }
}
