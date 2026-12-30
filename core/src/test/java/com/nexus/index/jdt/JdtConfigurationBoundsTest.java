package com.nexus.index.jdt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JdtConfigurationBoundsTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void acceptsMaximumTimeoutAndFallsBackOnlyWhenUnset() {
        assertEquals(
                JdtConfiguration.MAX_TIMEOUT_SECONDS,
                JdtConfiguration.parseBoundedPositiveLong(
                        JdtConfiguration.TIMEOUT_ENVIRONMENT_VARIABLE,
                        Long.toString(JdtConfiguration.MAX_TIMEOUT_SECONDS),
                        120L,
                        JdtConfiguration.MAX_TIMEOUT_SECONDS));
        assertEquals(
                120L,
                JdtConfiguration.parseBoundedPositiveLong(
                        JdtConfiguration.TIMEOUT_ENVIRONMENT_VARIABLE,
                        "   ",
                        120L,
                        JdtConfiguration.MAX_TIMEOUT_SECONDS));
    }

    @Test
    void rejectsInvalidOrOversizedTimeoutInsteadOfSilentlyFallingBack() {
        String oversizedTimeout = Long.toString(JdtConfiguration.MAX_TIMEOUT_SECONDS + 1L);
        assertThrows(IllegalArgumentException.class, () ->
                JdtConfiguration.parseBoundedPositiveLong(
                        JdtConfiguration.TIMEOUT_ENVIRONMENT_VARIABLE,
                        "abc",
                        120L,
                        JdtConfiguration.MAX_TIMEOUT_SECONDS));
        assertThrows(IllegalArgumentException.class, () ->
                JdtConfiguration.parseBoundedPositiveLong(
                        JdtConfiguration.TIMEOUT_ENVIRONMENT_VARIABLE,
                        oversizedTimeout,
                        120L,
                        JdtConfiguration.MAX_TIMEOUT_SECONDS));
    }

    @Test
    void acceptsMaximumSymbolCountAndRejectsOversizedValue() {
        String oversizedSymbols = Integer.toString(JdtConfiguration.MAX_SYMBOLS + 1);
        assertEquals(
                JdtConfiguration.MAX_SYMBOLS,
                JdtConfiguration.parseBoundedPositiveInt(
                        JdtConfiguration.MAX_SYMBOLS_ENVIRONMENT_VARIABLE,
                        Integer.toString(JdtConfiguration.MAX_SYMBOLS),
                        250,
                        JdtConfiguration.MAX_SYMBOLS));
        assertThrows(IllegalArgumentException.class, () ->
                JdtConfiguration.parseBoundedPositiveInt(
                        JdtConfiguration.MAX_SYMBOLS_ENVIRONMENT_VARIABLE,
                        oversizedSymbols,
                        250,
                        JdtConfiguration.MAX_SYMBOLS));
    }

    @Test
    void configurationEnforcesTheSameHardCaps() {
        Path installation = temporaryDirectory.resolve("jdtls");
        Path workspaces = temporaryDirectory.resolve("workspaces");

        Duration oversizedTimeout = Duration.ofSeconds(
                JdtConfiguration.MAX_TIMEOUT_SECONDS + 1L);
        assertThrows(IllegalArgumentException.class, () ->
                JdtProviders.configuration(
                        installation, workspaces, "java", oversizedTimeout, 250));
        Duration validTimeout = Duration.ofSeconds(120);
        assertThrows(IllegalArgumentException.class, () ->
                JdtProviders.configuration(
                        installation, workspaces, "java", validTimeout,
                        JdtConfiguration.MAX_SYMBOLS + 1));
    }
}
