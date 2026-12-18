package com.nexus.index.lock;

import com.nexus.config.NexusPaths;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ProjectIndexLockManagerTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void preventsASecondOwnerAndCanBeReacquiredAfterRelease() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        ProjectIndexLockManager firstManager = ProjectIndexLockManager.fileBacked(paths);
        ProjectIndexLockManager secondManager = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = UUID.randomUUID();

        try (ProjectIndexLockManager.LockHandle ignored = firstManager.acquire(projectId)) {
            assertThrows(IllegalStateException.class, () -> secondManager.acquire(projectId));
        }

        try (ProjectIndexLockManager.LockHandle ignored = secondManager.acquire(projectId)) {
            assertTrue(Files.isRegularFile(paths.projectIndexLock(projectId)));
        }
    }

    @Test
    void aMutationAlreadyInProgressRaisesTheTypedErrorThatIsStillAnIllegalStateException() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("busy-home"));
        ProjectIndexLockManager firstManager = ProjectIndexLockManager.fileBacked(paths);
        ProjectIndexLockManager secondManager = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = UUID.randomUUID();

        try (ProjectIndexLockManager.LockHandle ignored = firstManager.acquire(projectId)) {
            ProjectIndexBusyException busy = assertThrows(
                    ProjectIndexBusyException.class, () -> secondManager.acquire(projectId));
            assertEquals(projectId, busy.projectId());
            assertEquals("Une mutation d'index est déjà en cours pour le projet " + projectId, busy.getMessage());

            IllegalStateException caught = null;
            try {
                secondManager.acquire(projectId);
            } catch (IllegalStateException failure) {
                caught = failure;
            }
            assertTrue(caught instanceof ProjectIndexBusyException);
        }
    }

    @Test
    void allowsConcurrentReadersButExcludesWriters() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("read-home"));
        ProjectIndexLockManager manager = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = UUID.randomUUID();

        try (ProjectIndexLockManager.LockHandle first = manager.acquireRead(projectId);
             ProjectIndexLockManager.LockHandle second = manager.acquireRead(projectId)) {
            assertThrows(IllegalStateException.class, () -> manager.acquire(projectId));
        }

        assertDoesNotThrow(() -> {
            try (ProjectIndexLockManager.LockHandle ignored = manager.acquire(projectId)) {
                // Les deux lectures ont bien libéré le verrou partagé.
            }
        });
    }

    @Test
    void enforcesTheLockAcrossDistinctJvmProcessesAndReleasesIt() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("cross-process-home"));
        ProjectIndexLockManager manager = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = UUID.randomUUID();

        ProbeResult blocked;
        try (ProjectIndexLockManager.LockHandle ignored = manager.acquire(projectId)) {
            blocked = runProbe(paths, projectId);
        }

        assertEquals(ProjectIndexLockProbe.EXIT_BUSY, blocked.exitCode(), blocked.output());

        ProbeResult acquiredAfterRelease = runProbe(paths, projectId);
        assertEquals(ProjectIndexLockProbe.EXIT_ACQUIRED, acquiredAfterRelease.exitCode(), acquiredAfterRelease.output());

        ProbeResult reacquired = runProbe(paths, projectId);
        assertEquals(ProjectIndexLockProbe.EXIT_ACQUIRED, reacquired.exitCode(), reacquired.output());
    }

    @Test
    void enforcesReadWriteSemanticsAcrossDistinctJvmProcesses() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("cross-process-read-write-home"));
        ProjectIndexLockManager manager = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = UUID.randomUUID();

        try (ProjectIndexLockManager.LockHandle ignored = manager.acquireRead(projectId)) {
            ProbeResult concurrentReader = runProbe(paths, projectId, ProjectIndexLockProbe.MODE_READ);
            assertEquals(
                    ProjectIndexLockProbe.EXIT_ACQUIRED,
                    concurrentReader.exitCode(),
                    concurrentReader.output());

            ProbeResult blockedWriter = runProbe(paths, projectId, ProjectIndexLockProbe.MODE_WRITE);
            assertEquals(
                    ProjectIndexLockProbe.EXIT_BUSY,
                    blockedWriter.exitCode(),
                    blockedWriter.output());
        }

        try (ProjectIndexLockManager.LockHandle ignored = manager.acquire(projectId)) {
            ProbeResult blockedReader = runProbe(paths, projectId, ProjectIndexLockProbe.MODE_READ);
            assertEquals(
                    ProjectIndexLockProbe.EXIT_BUSY,
                    blockedReader.exitCode(),
                    blockedReader.output());

            ProbeResult blockedWriter = runProbe(paths, projectId, ProjectIndexLockProbe.MODE_WRITE);
            assertEquals(
                    ProjectIndexLockProbe.EXIT_BUSY,
                    blockedWriter.exitCode(),
                    blockedWriter.output());
        }
    }

    @Test
    void ignoresReleaseFailureWhenClosingTheChannelSucceeds() {
        assertDoesNotThrow(() -> ProjectIndexLockManager.releaseAndClose(
                () -> {
                    throw new IOException("release failed");
                },
                () -> {
                    // Channel close succeeded: the OS resource is released.
                }));
    }

    @Test
    void reportsCloseFailureAndRetainsReleaseFailureAsSuppressed() {
        IOException failure = assertThrows(IOException.class, () -> ProjectIndexLockManager.releaseAndClose(
                () -> {
                    throw new IOException("release failed");
                },
                () -> {
                    throw new IOException("close failed");
                }));

        assertEquals("close failed", failure.getMessage());
        assertEquals(1, failure.getSuppressed().length);
        assertEquals("release failed", failure.getSuppressed()[0].getMessage());
    }

    @Test
    void refusesASymbolicLockDirectory() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("symlink-home"));
        Files.createDirectories(paths.home());
        Path external = Files.createDirectories(temporaryDirectory.resolve("external-locks"));

        SymbolicLinks.createOrSkip(paths.locksDirectory(), external.toAbsolutePath());

        assertThrows(
                IOException.class,
                () -> ProjectIndexLockManager.fileBacked(paths).acquire(UUID.randomUUID()));
    }

    @Test
    void refusesASymbolicLockFileWithoutModifyingItsTarget() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("lock-file-home"));
        Files.createDirectories(paths.locksDirectory());
        Path victim = temporaryDirectory.resolve("victim.txt");
        Files.writeString(victim, "do-not-touch");
        UUID projectId = UUID.randomUUID();
        Path lockPath = paths.projectIndexLock(projectId);

        SymbolicLinks.createOrSkip(lockPath, victim.toAbsolutePath());

        assertThrows(
                IOException.class,
                () -> ProjectIndexLockManager.fileBacked(paths).acquire(projectId));
        assertEquals("do-not-touch", Files.readString(victim));
    }

    private static ProbeResult runProbe(NexusPaths paths, UUID projectId) throws Exception {
        return runProbe(paths, projectId, ProjectIndexLockProbe.MODE_WRITE);
    }

    private static ProbeResult runProbe(NexusPaths paths, UUID projectId, String mode) throws Exception {
        Process process = new ProcessBuilder(
                javaExecutable().toString(),
                "-cp",
                testClasspath(),
                ProjectIndexLockProbe.class.getName(),
                paths.home().toString(),
                projectId.toString(),
                mode)
                .redirectErrorStream(true)
                .start();

        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            fail("Le processus de qualification FileLock n'a pas terminé dans le délai imparti");
        }

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProbeResult(process.exitValue(), output);
    }

    private static Path javaExecutable() {
        boolean windows = System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
    }

    private static String testClasspath() {
        String surefireClasspath = System.getProperty("surefire.test.class.path");
        if (surefireClasspath != null && !surefireClasspath.isBlank()) {
            return surefireClasspath;
        }
        return System.getProperty("java.class.path");
    }

    private record ProbeResult(int exitCode, String output) {
    }
}
