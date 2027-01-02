package com.nexus.context.source;

import com.nexus.security.ProjectFileLimits;
import com.nexus.security.RedactedFileContent;

import java.util.Optional;

/**
 * Version complète d'un fichier, bornée puis redigée, pour les sources qui n'accèdent à la redaction
 * que par ce package (ARCH-0092).
 */
public final class RedactedFileVersion {

    private RedactedFileVersion() {
    }

    /** Taille maximale d'une version : la borne par fichier du processus. */
    public static long maxBytes() {
        return ProjectFileLimits.configuredMaxFileSize();
    }

    /** Voir {@link RedactedFileContent#redact(byte[])}. */
    public static Optional<byte[]> redact(byte[] content) {
        return RedactedFileContent.redact(content);
    }
}
