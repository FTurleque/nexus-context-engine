package com.nexus.search.semantic;

import com.nexus.index.IndexRepository;

import java.lang.reflect.Proxy;
import java.util.Map;

/** Fabrique de test de {@link SemanticSearchStrategy} : profil de contenu par défaut. */
public final class SemanticSearchStrategies {

    private SemanticSearchStrategies() {
    }

    public static SemanticSearchStrategy of(
            EmbeddingProvider provider, SemanticSearchIndex index, IndexRepository repository) {
        return new SemanticSearchStrategy(provider, index, repository, SemanticIndexingService.defaultProfileId());
    }

    /** Stratégie sur un index canonique sans fichier : {@code index} décide seul de sa compatibilité. */
    static SemanticSearchStrategy withoutFiles(EmbeddingProvider provider, SemanticSearchIndex index) {
        return of(provider, index, emptyRepository());
    }

    /** Port canonique d'un projet sans fichier, qui refuse tout autre appel. */
    static IndexRepository emptyRepository() {
        return (IndexRepository) Proxy.newProxyInstance(
                SemanticSearchStrategies.class.getClassLoader(),
                new Class<?>[] {IndexRepository.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "generation" -> 0L;
                    case "findFiles" -> Map.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
