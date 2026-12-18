package com.nexus.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code operational-logging}, sur un processus réel : avec
 * {@code NEXUS_LOG_LEVEL=DEBUG}, les journaux de la CLI vont sur stderr et stdout reste un unique
 * document JSON. Une valeur inconnue produit un avertissement en français sans changer le code de sortie.
 */
class NexusCliLogLevelProcessTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void debugLevelLeavesStdoutAsASingleJsonDocument() throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("project"));
        Files.writeString(root.resolve("README.md"), "# Démo\n");
        Path home = temporaryDirectory.resolve("nexus-home");

        Result added = run(home, "DEBUG", "project", "add", root.toString(), "debug-fixture", "--json");
        assertEquals(0, added.exitCode(), added.stderr());
        Result listed = run(home, "DEBUG", "project", "list", "--json");

        assertEquals(0, listed.exitCode(), listed.stderr());
        JsonNode document = new ObjectMapper().readTree(listed.stdout());
        assertTrue(document.toString().contains("debug-fixture"), listed.stdout());
        assertFalse(listed.stdout().contains("FINE"), listed.stdout());
        assertFalse(listed.stderr().contains("WARNING: NEXUS_LOG_LEVEL"), listed.stderr());
    }

    @Test
    void unknownLevelWarnsInFrenchOnStderrWithoutChangingTheExitCode() throws Exception {
        Path home = temporaryDirectory.resolve("nexus-home-unknown");

        Result result = run(home, "verbeux", "--version", "--json");

        assertEquals(0, result.exitCode(), result.stderr());
        assertTrue(result.stderr().contains("NEXUS_LOG_LEVEL=\"verbeux\" n'est pas un niveau de journalisation reconnu"),
                result.stderr());
        new ObjectMapper().readTree(result.stdout());
    }

    @Test
    void defaultLevelWritesNoLogLineOnStderrInNominalOperation() throws Exception {
        Path home = temporaryDirectory.resolve("nexus-home-default");

        Result result = run(home, null, "project", "list", "--json");

        assertEquals(0, result.exitCode(), result.stderr());
        new ObjectMapper().readTree(result.stdout());
        assertFalse(result.stderr().contains("INFO:"), result.stderr());
        assertFalse(result.stderr().contains("FINE:"), result.stderr());
    }

    private Result run(Path home, String level, String... arguments) throws IOException, InterruptedException {
        java.util.List<String> command = new java.util.ArrayList<>(java.util.List.of(
                Path.of(System.getProperty("java.home"), "bin",
                        System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString(),
                "--enable-native-access=ALL-UNNAMED",
                "-Dnexus.home=" + home.toAbsolutePath(),
                "-Duser.language=en",
                "-Duser.country=US",
                "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-cp",
                System.getProperty("java.class.path"),
                NexusCli.class.getName()));
        command.addAll(java.util.List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().remove("NEXUS_LOG_LEVEL");
        if (level != null) {
            builder.environment().put("NEXUS_LOG_LEVEL", level);
        }
        Path stdout = temporaryDirectory.resolve("stdout-" + System.nanoTime());
        Path stderr = temporaryDirectory.resolve("stderr-" + System.nanoTime());
        Process process = builder.redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "la CLI ne s'est pas arrêtée");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
        return new Result(
                process.exitValue(),
                Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }

    private record Result(int exitCode, String stdout, String stderr) {
    }
}
