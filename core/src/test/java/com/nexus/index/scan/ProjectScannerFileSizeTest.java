package com.nexus.index.scan;

import com.nexus.index.IndexingDiagnostic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProjectScannerFileSizeTest {

    @TempDir
    Path projectRoot;

    @Test
    void skipsOversizedSupportedFileBeforeIndexing() throws Exception {
        Path source = projectRoot.resolve("src/main/java/demo/Large.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "class Large { String value = \"01234567890123456789\"; }");

        ProjectScanResult result = ProjectScanners.withMaxFileSize(16).scanWithDiagnostics(projectRoot);

        assertEquals(0, result.files().size());
        assertEquals(1, result.skippedFiles());
        assertEquals(List.of(new IndexingDiagnostic("INDEX_FILE_TOO_LARGE", "fichier ignoré",
                "src/main/java/demo/Large.java", Files.size(source) + " octets > limite 16 octets")), result.diagnostics());
    }
}
