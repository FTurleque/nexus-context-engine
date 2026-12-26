package com.nexus.search.semantic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SemanticSearchConfigurationBoundsTest {

    @Test
    void acceptsOllamaConfigurationAtHardBoundaries() {
        assertEquals(
                SemanticSearchConfiguration.MAX_OLLAMA_DIMENSIONS,
                SemanticSearchConfiguration.boundedPositiveInt(
                        SemanticSearchConfiguration.OLLAMA_DIMENSIONS_ENV,
                        Integer.toString(SemanticSearchConfiguration.MAX_OLLAMA_DIMENSIONS),
                        SemanticSearchConfiguration.MAX_OLLAMA_DIMENSIONS));
        assertEquals(
                SemanticSearchConfiguration.MAX_OLLAMA_TIMEOUT_SECONDS,
                SemanticSearchConfiguration.boundedPositiveLong(
                        SemanticSearchConfiguration.OLLAMA_TIMEOUT_SECONDS_ENV,
                        Long.toString(SemanticSearchConfiguration.MAX_OLLAMA_TIMEOUT_SECONDS),
                        SemanticSearchConfiguration.MAX_OLLAMA_TIMEOUT_SECONDS));
    }

    @Test
    void acceptsTheSegmentLimitUpToItsHardBoundaryOnly() {
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "test/bounds";
            }

            @Override
            public int dimensions() {
                return 2;
            }

            @Override
            public float[] embed(String text) {
                return new float[] {1.0f, 0.0f};
            }
        };
        assertEquals(32, SemanticSearchConfiguration.enabled(provider).maxSegmentsPerFile());
        assertEquals(1, SemanticSearchConfiguration.enabled(provider, 8.0d, 1).maxSegmentsPerFile());
        assertEquals(256, SemanticSearchConfiguration.enabled(provider, 8.0d, 256).maxSegmentsPerFile());
        for (int refused : new int[] {0, 257}) {
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> SemanticSearchConfiguration.enabled(provider, 8.0d, refused));
            assertEquals("maxSegmentsPerFile doit être compris entre 1 et 256", failure.getMessage());
        }
    }

    @Test
    void rejectsOllamaConfigurationAboveHardBoundaries() {
        String oversizedDimensions = Integer.toString(SemanticSearchConfiguration.MAX_OLLAMA_DIMENSIONS + 1);
        String oversizedTimeout = Long.toString(SemanticSearchConfiguration.MAX_OLLAMA_TIMEOUT_SECONDS + 1L);
        assertThrows(IllegalArgumentException.class, () -> SemanticSearchConfiguration.boundedPositiveInt(
                SemanticSearchConfiguration.OLLAMA_DIMENSIONS_ENV,
                oversizedDimensions,
                SemanticSearchConfiguration.MAX_OLLAMA_DIMENSIONS));
        assertThrows(IllegalArgumentException.class, () -> SemanticSearchConfiguration.boundedPositiveLong(
                SemanticSearchConfiguration.OLLAMA_TIMEOUT_SECONDS_ENV,
                oversizedTimeout,
                SemanticSearchConfiguration.MAX_OLLAMA_TIMEOUT_SECONDS));
    }
}
