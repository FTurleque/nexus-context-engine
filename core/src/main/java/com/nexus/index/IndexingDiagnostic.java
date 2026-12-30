package com.nexus.index;

import com.nexus.paths.RepositoryPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Diagnostic d'une indexation, reconnu par son code. {@code PublicOutputProjection} le rend seule en texte.
 *
 * @param code identifiant stable, en majuscules
 * @param repositoryPath chemin relatif de l'entrée visée, ou {@code null} pour un diagnostic sans entrée
 * @param detail cause ou mesure, ou {@code null}
 */
public record IndexingDiagnostic(String code, String message, String repositoryPath, String detail) {

    /** Nombre de diagnostics détaillés d'un même code dans un rapport ; les suivants sont seulement comptés. */
    public static final int MAX_DETAILED_PER_CODE = 1_000;

    private static final Pattern CODE_FORMAT = Pattern.compile("[A-Z][A-Z0-9]*+(?:_[A-Z0-9]++)*+");

    public IndexingDiagnostic {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (!CODE_FORMAT.matcher(code).matches()) {
            throw new IllegalArgumentException("code must be an upper case identifier");
        }
        if (message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }
        if (repositoryPath != null) {
            new RepositoryPath(repositoryPath);
        }
    }

    /** Diagnostic qui ne vise aucune entrée : nombre agrégé ou bilan d'une étape. */
    public IndexingDiagnostic(String code, String message) {
        this(code, message, null, null);
    }

    /**
     * Garde, dans leur ordre, les {@link #MAX_DETAILED_PER_CODE} premiers diagnostics de chaque code. Le nombre
     * des autres suit à la fin, avec le même code, dans l'ordre des codes.
     */
    static List<IndexingDiagnostic> bounded(List<IndexingDiagnostic> diagnostics) {
        Map<String, Integer> counts = new TreeMap<>();
        List<IndexingDiagnostic> kept = new ArrayList<>();
        for (IndexingDiagnostic diagnostic : diagnostics) {
            if (counts.merge(diagnostic.code(), 1, Integer::sum) <= MAX_DETAILED_PER_CODE) {
                kept.add(diagnostic);
            }
        }
        counts.forEach((code, count) -> {
            if (count > MAX_DETAILED_PER_CODE) {
                kept.add(new IndexingDiagnostic(
                        code, "autres diagnostics non détaillés : " + (count - MAX_DETAILED_PER_CODE)));
            }
        });
        return List.copyOf(kept);
    }
}
