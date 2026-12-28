package com.nexus.index.scan;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Function;

/** Fabrique de test : scanner dont la lecture d'un fichier échoue après les contrôles du scan. */
public final class ProjectScanners {

    private ProjectScanners() {
    }

    public static ProjectScanner failingOn(String fileName, long maxFileSizeBytes, Function<Path, IOException> failure) {
        return new ProjectScanner(maxFileSizeBytes, ProjectScanLimits.defaults(), (file, maxBytes, debit) -> {
            if (file.getFileName().toString().equals(fileName)) {
                throw failure.apply(file);
            }
            return ProjectScanner.readContent(file, maxBytes, debit);
        });
    }
}
