package com.nexus.index.scan;

import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.ScannedFile;

import java.util.List;
import java.util.Objects;

/** Résultat observable d'un scan local avant analyse/indexation. */
public record ProjectScanResult(
        List<ScannedFile> files,
        int skippedFiles,
        List<IndexingDiagnostic> diagnostics) {

    /** Code des entrées écartées parce que le système en refuse l'accès. */
    static final String UNREADABLE_CODE = "INDEX_ENTRY_UNREADABLE";

    public ProjectScanResult {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (skippedFiles < 0) {
            throw new IllegalArgumentException("skippedFiles must not be negative");
        }
        files = List.copyOf(files);
        diagnostics = List.copyOf(diagnostics);
    }

    /** Chemins des fichiers et répertoires écartés parce que le système en refuse l'accès, triés. */
    public List<String> unreadablePaths() {
        return diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().equals(UNREADABLE_CODE))
                .map(IndexingDiagnostic::repositoryPath)
                .toList();
    }
}
