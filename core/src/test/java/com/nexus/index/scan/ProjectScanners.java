package com.nexus.index.scan;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Function;

/** Fabrique de test de {@link ProjectScanner} : bornes par défaut, ou lecture d'un fichier en échec. */
public final class ProjectScanners {

    private ProjectScanners() {
    }

    public static ProjectScanner withDefaults() {
        return withMaxFileSize(ProjectScanner.DEFAULT_MAX_FILE_SIZE_BYTES);
    }

    public static ProjectScanner withMaxFileSize(long maxFileSizeBytes) {
        return new ProjectScanner(maxFileSizeBytes, ProjectScanLimits.defaults());
    }

    public static ProjectScanner withLimits(long maxFileSizeBytes, int maxFiles, long maxTotalBytes) {
        return new ProjectScanner(maxFileSizeBytes, new ProjectScanLimits(maxFiles, maxTotalBytes));
    }

    /** La lecture de {@code fileName} échoue après les contrôles du scan. */
    public static ProjectScanner failingOn(String fileName, long maxFileSizeBytes, Function<Path, IOException> failure) {
        return new ProjectScanner(maxFileSizeBytes, ProjectScanLimits.defaults(), (file, maxBytes, debit) -> {
            if (file.getFileName().toString().equals(fileName)) {
                throw failure.apply(file);
            }
            return ProjectScanner.readContent(file, maxBytes, debit);
        });
    }
}
