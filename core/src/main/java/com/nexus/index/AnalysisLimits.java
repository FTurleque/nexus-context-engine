package com.nexus.index;

/**
 * Bornes de cardinalité pour l'analyse locale d'un fichier source.
 *
 * <p>Les limites sont appliquées pendant l'extraction des faits afin d'éviter
 * de matérialiser des collections disproportionnées avant l'écriture SQLite/Lucene.</p>
 */
public record AnalysisLimits(int maxSymbolsPerFile, int maxRelationsPerFile, int maxSupertypeCharactersPerFile) {

    public static final int DEFAULT_MAX_SYMBOLS_PER_FILE = 20_000;
    public static final int DEFAULT_MAX_RELATIONS_PER_FILE = 10_000;
    /**
     * Volume cumulé des noms de type et de supertype d'un fichier : un nom importé, écrit une fois, est
     * recopié dans chaque relation. Vaut une centaine de caractères par relation à la borne de relations.
     */
    public static final int DEFAULT_MAX_SUPERTYPE_CHARACTERS_PER_FILE = 1_048_576;

    public AnalysisLimits {
        if (maxSymbolsPerFile <= 0) {
            throw new IllegalArgumentException("maxSymbolsPerFile must be greater than zero");
        }
        if (maxRelationsPerFile <= 0) {
            throw new IllegalArgumentException("maxRelationsPerFile must be greater than zero");
        }
        if (maxSupertypeCharactersPerFile <= 0) {
            throw new IllegalArgumentException("maxSupertypeCharactersPerFile must be greater than zero");
        }
    }

    public AnalysisLimits(int maxSymbolsPerFile, int maxRelationsPerFile) {
        this(maxSymbolsPerFile, maxRelationsPerFile, DEFAULT_MAX_SUPERTYPE_CHARACTERS_PER_FILE);
    }

    public static AnalysisLimits defaults() {
        return new AnalysisLimits(DEFAULT_MAX_SYMBOLS_PER_FILE, DEFAULT_MAX_RELATIONS_PER_FILE);
    }
}
