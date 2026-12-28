package com.nexus.index;

import com.nexus.paths.RepositoryPath;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record IndexedFile(
        long id,
        UUID projectId,
        String relativePath,
        String language,
        long sizeBytes,
        String contentHash,
        Instant modifiedAt,
        int estimatedTokens,
        FileCategory category) {

    public IndexedFile {
        Objects.requireNonNull(projectId, "projectId");
        new RepositoryPath(relativePath);
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(modifiedAt, "modifiedAt");
        Objects.requireNonNull(category, "category");
    }

    /**
     * Seule règle « fichier modifié » de l'indexation incrémentale et de la fraîcheur : contenu, langage ou
     * catégorie différent. Taille, date et estimation de tokens n'y entrent pas.
     */
    public boolean differsFrom(ScannedFile scanned) {
        return !contentHash.equals(scanned.contentHash())
                || !language.equals(scanned.language())
                || category != scanned.category();
    }
}
