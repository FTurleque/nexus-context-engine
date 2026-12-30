package com.nexus.index;

import com.nexus.paths.RepositoryPath;
import com.nexus.security.redaction.RedactedText;
import com.nexus.security.redaction.SensitiveContentRedactor;


import java.util.List;
import java.util.Objects;

/**
 * Document destiné aux index dérivés. {@code content} est le contenu à indexer ; {@code redacted}
 * est présent quand ce contenu a été redigé par l'indexation, sous la version de politique qu'il
 * porte. Un document sans marque, ou marqué sous une autre version, est redigé par l'index qui le reçoit.
 */
public record SearchDocument(
        String relativePath,
        String language,
        FileCategory category,
        String content,
        List<CodeSymbol> symbols,
        RedactedText redacted) {

    /** Document au contenu non redigé : l'index qui le reçoit le redige. */
    public SearchDocument(
            String relativePath,
            String language,
            FileCategory category,
            String content,
            List<CodeSymbol> symbols) {
        this(relativePath, language, category, content, symbols, null);
    }

    /** Document dont le contenu a déjà été redigé par {@link SensitiveContentRedactor#redactMarked}. */
    public static SearchDocument redacted(
            String relativePath,
            String language,
            FileCategory category,
            RedactedText redacted,
            List<CodeSymbol> symbols) {
        Objects.requireNonNull(redacted, "redacted");
        return new SearchDocument(relativePath, language, category, redacted.value(), symbols, redacted);
    }

    public SearchDocument {
        new RepositoryPath(relativePath);
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(symbols, "symbols");
        symbols = List.copyOf(symbols);
        if (redacted != null && !redacted.value().equals(content)) {
            throw new IllegalArgumentException("Le contenu marqué redigé doit être celui du document");
        }
    }

    /**
     * Contenu sûr pour un index dérivé : le contenu marqué à la version courante tel quel, sinon le
     * contenu redigé ici. Peut lever {@link com.nexus.security.redaction.OversizedSecretException}.
     */
    public String safeContent() {
        if (redacted != null && redacted.isCurrent()) {
            return content;
        }
        return SensitiveContentRedactor.redact(content);
    }
}
