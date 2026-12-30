package com.nexus.context.source.git;

import com.nexus.context.model.GitCacheStatistics;

import java.io.IOException;
import java.util.Optional;

/**
 * Source locale de contexte Git. Les implémentations doivent rester en lecture seule.
 */
public interface GitContextSourceProvider {

    String id();

    GitContextResult discover(GitContextQuery query) throws IOException;

    /**
     * Compteurs d'un éventuel cache du provider (entrées, hits, misses, évictions, capacité),
     * exposés par les métadonnées {@code explain}. Vide pour un provider sans cache.
     */
    default Optional<GitCacheStatistics> cacheStatistics() {
        return Optional.empty();
    }
}
