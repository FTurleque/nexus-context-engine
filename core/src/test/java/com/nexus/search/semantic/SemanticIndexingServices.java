package com.nexus.search.semantic;

/** Fabrique de test de {@link SemanticIndexingService} : taille de segment, lot et segments par défaut. */
public final class SemanticIndexingServices {

    private SemanticIndexingServices() {
    }

    public static SemanticIndexingService of(EmbeddingProvider provider, SemanticSearchIndex index) {
        return of(provider, index, SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS);
    }

    public static SemanticIndexingService of(
            EmbeddingProvider provider, SemanticSearchIndex index, int maxEmbeddingChars) {
        return of(provider, index, maxEmbeddingChars, SemanticIndexingService.DEFAULT_BATCH_SIZE);
    }

    public static SemanticIndexingService of(
            EmbeddingProvider provider, SemanticSearchIndex index, int maxEmbeddingChars, int batchSize) {
        return new SemanticIndexingService(provider, index, maxEmbeddingChars, batchSize,
                SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE);
    }
}
