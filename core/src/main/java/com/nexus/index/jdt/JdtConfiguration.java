package com.nexus.index.jdt;

import com.nexus.config.NexusPaths;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Configuration résolue du provider JDT LS. {@code trustedProjectRoots} reprend la valeur brute de
 * {@value BoundedJdtProcessBuilder#TRUSTED_PROJECT_ROOTS_ENVIRONMENT_VARIABLE} (racines séparées
 * par le séparateur de chemins de la plateforme) ; {@code null} n'approuve aucun projet.
 */
public record JdtConfiguration(
        Path installationDirectory,
        Path workspaceRoot,
        String javaCommand,
        Duration timeout,
        int maxSymbols,
        String trustedProjectRoots) {

    public static final String HOME_ENVIRONMENT_VARIABLE = "NEXUS_JDTLS_HOME";
    public static final String JAVA_ENVIRONMENT_VARIABLE = "NEXUS_JDTLS_JAVA";
    public static final String TIMEOUT_ENVIRONMENT_VARIABLE = "NEXUS_JDTLS_TIMEOUT_SECONDS";
    public static final String MAX_SYMBOLS_ENVIRONMENT_VARIABLE = "NEXUS_JDTLS_MAX_SYMBOLS";

    private static final int DEFAULT_MAX_SYMBOLS = 250;
    private static final long DEFAULT_TIMEOUT_SECONDS = 120L;
    static final int MAX_SYMBOLS = 10_000;
    static final long MAX_TIMEOUT_SECONDS = 3_600L;

    /** Configuration sans racine approuvée : JDT LS refusera tout projet. */
    public JdtConfiguration(
            Path installationDirectory,
            Path workspaceRoot,
            String javaCommand,
            Duration timeout,
            int maxSymbols) {
        this(installationDirectory, workspaceRoot, javaCommand, timeout, maxSymbols, null);
    }

    public JdtConfiguration {
        Objects.requireNonNull(installationDirectory, "installationDirectory");
        Objects.requireNonNull(workspaceRoot, "workspaceRoot");
        Objects.requireNonNull(javaCommand, "javaCommand");
        Objects.requireNonNull(timeout, "timeout");
        installationDirectory = installationDirectory.toAbsolutePath().normalize();
        workspaceRoot = workspaceRoot.toAbsolutePath().normalize();
        if (javaCommand.isBlank()) {
            throw new IllegalArgumentException("javaCommand ne doit pas être vide");
        }
        if (timeout.isZero() || timeout.isNegative()
                || timeout.compareTo(Duration.ofSeconds(MAX_TIMEOUT_SECONDS)) > 0) {
            throw new IllegalArgumentException(
                    "timeout doit être compris entre 1 seconde et " + MAX_TIMEOUT_SECONDS + " secondes");
        }
        if (maxSymbols <= 0 || maxSymbols > MAX_SYMBOLS) {
            throw new IllegalArgumentException(
                    "maxSymbols doit être compris entre 1 et " + MAX_SYMBOLS);
        }
    }

    /**
     * Résout la configuration opt-in du provider depuis l'environnement fourni par la composition
     * root. Sans {@value #HOME_ENVIRONMENT_VARIABLE}, le provider est absent.
     */
    public static Optional<JdtConfiguration> from(NexusPaths paths, Map<String, String> environment) {
        Objects.requireNonNull(paths, "paths");
        Objects.requireNonNull(environment, "environment");
        String configuredHome = environment.get(HOME_ENVIRONMENT_VARIABLE);
        if (configuredHome == null || configuredHome.isBlank()) {
            return Optional.empty();
        }
        String javaCommand = environmentOrDefault(environment, JAVA_ENVIRONMENT_VARIABLE, "java");
        long timeoutSeconds = parseBoundedPositiveLong(
                TIMEOUT_ENVIRONMENT_VARIABLE, environment.get(TIMEOUT_ENVIRONMENT_VARIABLE),
                DEFAULT_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS);
        int maxSymbols = parseBoundedPositiveInt(
                MAX_SYMBOLS_ENVIRONMENT_VARIABLE, environment.get(MAX_SYMBOLS_ENVIRONMENT_VARIABLE),
                DEFAULT_MAX_SYMBOLS, MAX_SYMBOLS);
        return Optional.of(new JdtConfiguration(
                Path.of(configuredHome),
                paths.jdtWorkspacesDirectory(),
                javaCommand,
                Duration.ofSeconds(timeoutSeconds),
                maxSymbols,
                environment.get(BoundedJdtProcessBuilder.TRUSTED_PROJECT_ROOTS_ENVIRONMENT_VARIABLE)));
    }

    private static String environmentOrDefault(Map<String, String> environment, String name, String defaultValue) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    static int parseBoundedPositiveInt(String name, String rawValue, int defaultValue, int maximum) {
        long parsed = parseBoundedPositiveLong(name, rawValue, defaultValue, maximum);
        if (parsed > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(name + " dépasse la capacité entière supportée: " + parsed);
        }
        return (int) parsed;
    }

    static long parseBoundedPositiveLong(String name, String rawValue, long defaultValue, long maximum) {
        if (rawValue == null || rawValue.isBlank()) {
            return defaultValue;
        }
        final long parsed;
        try {
            parsed = Long.parseLong(rawValue.trim());
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException(name + " doit être un entier compris entre 1 et " + maximum, invalid);
        }
        if (parsed <= 0 || parsed > maximum) {
            throw new IllegalArgumentException(
                    name + " doit être compris entre 1 et " + maximum + " (reçu " + parsed + ")");
        }
        return parsed;
    }
}
