package com.nexus.index;

import com.nexus.paths.RepositoryPath;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;

public record ScannedFile(
        Path absolutePath,
        String relativePath,
        String language,
        long sizeBytes,
        String contentHash,
        Instant modifiedAt,
        int estimatedTokens,
        FileCategory category) {

    public ScannedFile {
        Objects.requireNonNull(absolutePath, "absolutePath");
        new RepositoryPath(relativePath);
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(modifiedAt, "modifiedAt");
        Objects.requireNonNull(category, "category");
        absolutePath = absolutePath.toAbsolutePath().normalize();
    }

    /**
     * Chemin parcouru par le scan, celui de {@link #relativePath()}. {@link #absolutePath()} est le chemin réel
     * contrôlé, qui sert aux lectures : il diffère derrière une jonction Windows.
     */
    public Path traversedPath(Path projectRoot) {
        return new RepositoryPath(relativePath).resolve(projectRoot);
    }
}
