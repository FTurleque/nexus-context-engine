package com.nexus.search.candidate;

import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Candidat de recherche ; {@code semanticRange}, nullable, est la plage du segment sémantique le mieux noté ;
 * {@code testFile} dit que le scan a classé son fichier {@link com.nexus.index.FileCategory#TEST}.
 */
public record SearchCandidate(
        String id,
        CandidateType type,
        Path path,
        CodeSymbol symbol,
        String excerpt,
        Map<String, Double> signals,
        LineRange semanticRange,
        boolean testFile) {

    /** Candidat hors fichier de test. */
    public SearchCandidate(
            String id,
            CandidateType type,
            Path path,
            CodeSymbol symbol,
            String excerpt,
            Map<String, Double> signals,
            LineRange semanticRange) {
        this(id, type, path, symbol, excerpt, signals, semanticRange, false);
    }

    /** Candidat hors fichier de test et sans plage sémantique. */
    public SearchCandidate(
            String id,
            CandidateType type,
            Path path,
            CodeSymbol symbol,
            String excerpt,
            Map<String, Double> signals) {
        this(id, type, path, symbol, excerpt, signals, null);
    }

    /** Le même candidat, marqué d'après la catégorie que le scan donne à son fichier. */
    public SearchCandidate inCategory(FileCategory category) {
        return new SearchCandidate(
                id, type, path, symbol, excerpt, signals, semanticRange, category == FileCategory.TEST);
    }

    /**
     * Vrai quand {@code reference} est le nom ou le nom qualifié du symbole trouvé, ou la fin de ce nom
     * qualifié à partir d'un type ({@code Classe#methode}, {@code Classe.methode}). La casse et la liste
     * des paramètres sont ignorées.
     */
    public boolean hasSymbolNamed(String reference) {
        if (symbol == null) {
            return false;
        }
        if (reference.equalsIgnoreCase(symbol.name()) || reference.equalsIgnoreCase(symbol.qualifiedName())) {
            return true;
        }
        String wanted = memberPath(reference);
        return wanted.indexOf('.') >= 0 && ("." + memberPath(symbol.qualifiedName())).endsWith("." + wanted);
    }

    private static String memberPath(String name) {
        int parameters = name.indexOf('(');
        String bare = parameters < 0 ? name : name.substring(0, parameters);
        return bare.replace('#', '.').toLowerCase(Locale.ROOT);
    }

    public SearchCandidate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(excerpt, "excerpt");
        Objects.requireNonNull(signals, "signals");
        signals.forEach((signal, value) -> {
            Objects.requireNonNull(signal, "signal name");
            Objects.requireNonNull(value, "signal value");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException(
                        "Search signal '" + signal + "' must be finite: " + value);
            }
        });
        signals = Map.copyOf(signals);
    }
}
