package com.nexus.testsupport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Création de jonctions Windows pour les tests d'évasion de chemin. */
public final class WindowsJunctions {

    private WindowsJunctions() {
    }

    /** Chemin absolu de l'interpréteur Windows : {@code ComSpec}, sinon {@code %SystemRoot%\\System32\\cmd.exe}. */
    private static Path windowsCommandInterpreter() {
        String comSpec = System.getenv("ComSpec");
        Path interpreter = comSpec != null && !comSpec.isBlank()
                ? Path.of(comSpec)
                : Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe");
        if (!interpreter.isAbsolute() || !Files.isRegularFile(interpreter)) {
            throw new AssertionError("Interpréteur de commandes Windows introuvable : " + interpreter);
        }
        return interpreter;
    }

    /** Crée une jonction Windows ({@code mklink /J}, sans droit d'administrateur) ; un échec échoue le test. */
    public static void create(Path link, Path target) throws IOException {
        Process process = new ProcessBuilder(
                windowsCommandInterpreter().toString(), "/c", "mklink", "/J", link.toAbsolutePath().toString(), target.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit;
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new AssertionError("mklink /J n'a pas rendu la main en 30 s : " + link);
            }
            exit = process.exitValue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Création de la jonction interrompue : " + link, interrupted);
        }
        if (exit != 0) {
            throw new AssertionError("mklink /J a échoué (code " + exit + ") : " + output);
        }
    }
}
