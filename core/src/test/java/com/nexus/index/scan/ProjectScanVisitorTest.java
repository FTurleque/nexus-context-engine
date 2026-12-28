package com.nexus.index.scan;

import com.nexus.security.ProjectPathGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Erreurs que le système ne rend pas à la demande : elles sont présentées directement au visiteur. */
class ProjectScanVisitorTest {

    @TempDir
    Path temporaryDirectory;

    private Path root;
    private ProjectScanVisitor visitor;

    @BeforeEach
    void visitor() throws IOException {
        ProjectPathGuard guard = new ProjectPathGuard(temporaryDirectory);
        root = guard.root();
        visitor = new ProjectScanVisitor(guard, 1024L, ProjectScanLimits.defaults(), ProjectScanner::readContent);
    }

    @Test
    void aFileThatVanishesBeforeItsControlFailsTheScan() throws IOException {
        Path file = Files.writeString(root.resolve("a.txt"), "a");
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
        Files.delete(file);

        assertNamed("a.txt (NoSuchFileException)", () -> visitor.visitFile(file, attributes));
    }

    @Test
    void onlyADeniedAccessSkipsAnEntryThatIsNotOpenedForItsContent() throws IOException {
        Path directory = Files.createDirectory(root.resolve("data"));

        assertNamed("data (panne)", () -> visitor.visitFileFailed(
                directory, new FileSystemException(directory.toString(), null, "panne")));
        visitor.visitFileFailed(directory, new AccessDeniedException(directory.toString()));
        assertEquals(List.of("data"), visitor.result().unreadablePaths());
    }

    @Test
    void aListingThatStopsIsNamedWithoutAbsolutePath() throws IOException {
        Path directory = Files.createDirectory(root.resolve("data"));

        assertNamed("data (panne)", () -> visitor.postVisitDirectory(
                directory, new FileSystemException(directory.toString(), null, "panne")));
        assertEquals("Racine du projet illisible", assertThrows(IOException.class, () ->
                visitor.postVisitDirectory(root, new IOException("panne"))).getMessage());
    }

    @Test
    void aDirectoryThatVanishesIsNamedWithoutAbsolutePath() throws IOException {
        Path directory = Files.createDirectory(root.resolve("data"));
        BasicFileAttributes attributes = Files.readAttributes(directory, BasicFileAttributes.class);
        Files.delete(directory);

        IOException failure = assertThrows(IOException.class, () -> visitor.preVisitDirectory(directory, attributes));
        assertEquals("Lecture impossible dans le projet : data", failure.getMessage().split(" \\(")[0]);
    }

    private static void assertNamed(String entry, org.junit.jupiter.api.function.Executable visit) {
        assertEquals("Lecture impossible dans le projet : " + entry, assertThrows(IOException.class, visit).getMessage());
    }
}
