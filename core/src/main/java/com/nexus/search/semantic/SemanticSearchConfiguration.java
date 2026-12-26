package com.nexus.search.semantic;

import java.util.Objects;
import java.util.Optional;

/** Configuration explicite de la capacité sémantique. */
public final class SemanticSearchConfiguration {

    public static final double DEFAULT_SEMANTIC_RRF_WEIGHT = 8.0d;
    public static final double MAX_SEMANTIC_RRF_WEIGHT = 10.0d;
    public static final int DEFAULT_MAX_SEGMENTS_PER_FILE = 32;
    public static final int MAX_SEGMENTS_PER_FILE_LIMIT = 256;
    public static final int MAX_OLLAMA_DIMENSIONS = 1024;
    public static final long MAX_OLLAMA_TIMEOUT_SECONDS = 600L;

    public static final String PROVIDER_ENV = "NEXUS_SEMANTIC_PROVIDER";
    public static final String RRF_WEIGHT_ENV = "NEXUS_SEMANTIC_RRF_WEIGHT";
    public static final String MAX_SEGMENTS_PER_FILE_ENV = "NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE";
    public static final String OLLAMA_BASE_URL_ENV = "NEXUS_OLLAMA_BASE_URL";
    public static final String ALLOW_INSECURE_REMOTE_OLLAMA_ENV = "NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA";
    /**
     * Indice de runtime positionné par le template Docker Compose ({@code NEXUS_RUNTIME=docker}).
     * Il permet de résoudre une URL Ollama de bouclage vers {@code host.docker.internal} lorsque
     * NEXUS s'exécute en conteneur, y compris si le {@code .env} contient encore {@code 127.0.0.1}.
     */
    public static final String RUNTIME_ENV = "NEXUS_RUNTIME";
    public static final String OLLAMA_MODEL_ENV = "NEXUS_OLLAMA_EMBEDDING_MODEL";
    public static final String OLLAMA_DIMENSIONS_ENV = "NEXUS_OLLAMA_EMBEDDING_DIMENSIONS";
    public static final String OLLAMA_TIMEOUT_SECONDS_ENV = "NEXUS_OLLAMA_TIMEOUT_SECONDS";

    private static final SemanticSearchConfiguration DISABLED =
            new SemanticSearchConfiguration(null, DEFAULT_SEMANTIC_RRF_WEIGHT, DEFAULT_MAX_SEGMENTS_PER_FILE);

    private final EmbeddingProvider embeddingProvider;
    private final double semanticRrfWeight;
    private final int maxSegmentsPerFile;

    private SemanticSearchConfiguration(
            EmbeddingProvider embeddingProvider, double semanticRrfWeight, int maxSegmentsPerFile) {
        if (!Double.isFinite(semanticRrfWeight)
                || semanticRrfWeight <= 0.0d
                || semanticRrfWeight > MAX_SEMANTIC_RRF_WEIGHT) {
            throw new IllegalArgumentException(
                    "semanticRrfWeight doit être strictement supérieur à 0.0 et au plus " + MAX_SEMANTIC_RRF_WEIGHT);
        }
        requireMaxSegmentsPerFile(maxSegmentsPerFile);
        this.embeddingProvider = embeddingProvider;
        this.semanticRrfWeight = semanticRrfWeight;
        this.maxSegmentsPerFile = maxSegmentsPerFile;
    }

    public static SemanticSearchConfiguration disabled() {
        return DISABLED;
    }

    public static SemanticSearchConfiguration enabled(EmbeddingProvider embeddingProvider) {
        return enabled(embeddingProvider, DEFAULT_SEMANTIC_RRF_WEIGHT);
    }

    public static SemanticSearchConfiguration enabled(
            EmbeddingProvider embeddingProvider,
            double semanticRrfWeight) {
        return enabled(embeddingProvider, semanticRrfWeight, DEFAULT_MAX_SEGMENTS_PER_FILE);
    }

    public static SemanticSearchConfiguration enabled(
            EmbeddingProvider embeddingProvider,
            double semanticRrfWeight,
            int maxSegmentsPerFile) {
        return new SemanticSearchConfiguration(
                Objects.requireNonNull(embeddingProvider, "embeddingProvider"),
                semanticRrfWeight,
                maxSegmentsPerFile);
    }

    public boolean enabled() {
        return embeddingProvider != null;
    }

    public Optional<EmbeddingProvider> embeddingProvider() {
        return Optional.ofNullable(embeddingProvider);
    }

    public double semanticRrfWeight() {
        return semanticRrfWeight;
    }

    public int maxSegmentsPerFile() {
        return maxSegmentsPerFile;
    }

    static void requireMaxSegmentsPerFile(int maxSegmentsPerFile) {
        if (maxSegmentsPerFile <= 0 || maxSegmentsPerFile > MAX_SEGMENTS_PER_FILE_LIMIT) {
            throw new IllegalArgumentException(
                    "maxSegmentsPerFile doit être compris entre 1 et " + MAX_SEGMENTS_PER_FILE_LIMIT);
        }
    }

    public static int boundedPositiveInt(String name, String value, int maximum) {
        if (maximum <= 0) {
            throw new IllegalArgumentException("maximum doit être strictement positif");
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0 || parsed > maximum) {
                throw new IllegalArgumentException(name + " doit être compris entre 1 et " + maximum);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " doit être un entier", exception);
        }
    }

    public static long boundedPositiveLong(String name, String value, long maximum) {
        if (maximum <= 0L) {
            throw new IllegalArgumentException("maximum doit être strictement positif");
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0L || parsed > maximum) {
                throw new IllegalArgumentException(name + " doit être compris entre 1 et " + maximum);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " doit être un entier", exception);
        }
    }
}
