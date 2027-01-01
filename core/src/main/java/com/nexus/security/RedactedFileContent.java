package com.nexus.security;

import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Version complète d'un fichier, redigée avant qu'un extrait n'en soit tiré : un extrait redigé seul
 * ne voit pas une valeur sensible ouverte avant lui.
 */
public final class RedactedFileContent {

    private static final byte[] UTF_8_MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private RedactedFileContent() {
    }

    /**
     * @param content octets de la version entière, déjà bornés par l'appelant
     * @return la version redigée dans son encodage d'origine, avec le même nombre de lignes ; vide quand
     *         le contenu n'est pas du texte, que la redaction le refuse ou que le nombre de lignes change.
     *         Aucune partie du contenu n'accompagne un refus.
     */
    public static Optional<byte[]> redact(byte[] content) {
        ProjectTextDecoder.TextKind kind = ProjectTextDecoder.classify(content);
        if (kind == ProjectTextDecoder.TextKind.BINARY || kind == ProjectTextDecoder.TextKind.UTF_16_BOM) {
            return Optional.empty();
        }
        String text = ProjectTextDecoder.decode(content, kind);
        String redacted;
        try {
            redacted = SensitiveContentRedactor.redactMarked(text).value();
        } catch (OversizedSecretException refused) {
            return Optional.empty();
        }
        Charset charset = kind == ProjectTextDecoder.TextKind.ISO_8859_1
                ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8;
        ByteArrayOutputStream output = new ByteArrayOutputStream(content.length);
        if (startsWithUtf8Mark(content, kind)) {
            output.writeBytes(UTF_8_MARK);
        }
        output.writeBytes(redacted.getBytes(charset));
        byte[] result = output.toByteArray();
        return lines(result) == lines(content) ? Optional.of(result) : Optional.empty();
    }

    private static boolean startsWithUtf8Mark(byte[] content, ProjectTextDecoder.TextKind kind) {
        return kind == ProjectTextDecoder.TextKind.UTF_8 && content.length >= UTF_8_MARK.length
                && content[0] == UTF_8_MARK[0] && content[1] == UTF_8_MARK[1] && content[2] == UTF_8_MARK[2];
    }

    /** Nombre de lignes au sens de Git : chaque LF, puis la dernière ligne sans fin. */
    private static int lines(byte[] content) {
        int count = 0;
        for (byte value : content) {
            if (value == '\n') {
                count++;
            }
        }
        return content.length > 0 && content[content.length - 1] != '\n' ? count + 1 : count;
    }
}
