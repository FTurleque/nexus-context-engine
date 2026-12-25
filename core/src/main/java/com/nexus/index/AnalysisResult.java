package com.nexus.index;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Faits extraits d'un fichier. {@code diagnostics} dit ce que l'analyse a omis, sans chemin : l'indexation
 * l'ajoute.
 */
public record AnalysisResult(
        Path file,
        String language,
        List<CodeSymbol> symbols,
        List<SymbolRelation> relations,
        List<String> diagnostics) {

    public AnalysisResult(Path file, String language, List<CodeSymbol> symbols, List<SymbolRelation> relations) {
        this(file, language, symbols, relations, List.of());
    }

    public AnalysisResult {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(relations, "relations");
        Objects.requireNonNull(diagnostics, "diagnostics");
        symbols = List.copyOf(symbols);
        relations = List.copyOf(relations);
        diagnostics = List.copyOf(diagnostics);
    }
}
