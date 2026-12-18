package com.nexus.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectFileLimitsTest {

    @AfterEach
    void resetProcessState() {
        ProjectFileLimits.resetForTests();
    }

    private static long resolve(String configured) {
        return ProjectFileLimits.maxFileSize(Map.of(ProjectFileLimits.MAX_FILE_SIZE_ENVIRONMENT_VARIABLE, configured));
    }

    @Test
    void keepsTheDefaultWhenTheVariableIsAbsentOrBlank() {
        assertEquals(ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, ProjectFileLimits.maxFileSize(Map.of()));
        assertEquals(ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, resolve("  "));
    }

    @Test
    void acceptsConfiguredValuesUpToTheHardMaximum() {
        assertEquals(1L, resolve("1"));
        assertEquals(
                ProjectFileLimits.MAX_CONFIGURABLE_FILE_SIZE_BYTES,
                resolve(Long.toString(ProjectFileLimits.MAX_CONFIGURABLE_FILE_SIZE_BYTES)));
    }

    @Test
    void rejectsNonPositiveAndExcessiveConfiguredValues() {
        assertThrows(IllegalArgumentException.class, () -> resolve("0"));
        assertThrows(IllegalArgumentException.class, () -> resolve("-1"));
        IllegalArgumentException excessive = assertThrows(IllegalArgumentException.class, () -> resolve(
                Long.toString(ProjectFileLimits.MAX_CONFIGURABLE_FILE_SIZE_BYTES + 1L)));
        assertEquals(ProjectFileLimits.MAX_FILE_SIZE_ENVIRONMENT_VARIABLE + " doit être compris entre 1 et "
                + ProjectFileLimits.MAX_CONFIGURABLE_FILE_SIZE_BYTES + " octets", excessive.getMessage());
    }

    @Test
    void rejectsMalformedConfiguredValues() {
        IllegalArgumentException malformed = assertThrows(IllegalArgumentException.class, () -> resolve("not-a-number"));
        assertEquals(ProjectFileLimits.MAX_FILE_SIZE_ENVIRONMENT_VARIABLE + " doit être un entier en octets",
                malformed.getMessage());
    }

    @Test
    void aDifferentLimitIsRefusedAndTheInstalledLimitStaysInForce() {
        ProjectFileLimits.configure(1024L);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> ProjectFileLimits.configure(2048L));

        assertTrue(refused.getMessage().contains(ProjectFileLimits.MAX_FILE_SIZE_ENVIRONMENT_VARIABLE), refused.getMessage());
        assertEquals(1024L, ProjectFileLimits.configuredMaxFileSize());
    }

    @Test
    void theSameLimitIsAcceptedWithoutEffect() {
        ProjectFileLimits.configure(1024L);

        assertDoesNotThrow(() -> ProjectFileLimits.configure(1024L));

        assertEquals(1024L, ProjectFileLimits.configuredMaxFileSize());
    }

    @Test
    void anInvalidLimitIsStillRefusedAsAnInvalidArgumentBeforeAnyComparison() {
        ProjectFileLimits.configure(1024L);

        assertThrows(IllegalArgumentException.class, () -> ProjectFileLimits.configure(0L));
        assertEquals(1024L, ProjectFileLimits.configuredMaxFileSize());
    }

    @Test
    void resetForTestsAllowsAnotherLimitAndRestoresTheDefault() {
        ProjectFileLimits.configure(1024L);
        ProjectFileLimits.resetForTests();

        assertEquals(ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, ProjectFileLimits.configuredMaxFileSize());
        assertDoesNotThrow(() -> ProjectFileLimits.configure(2048L));
        assertEquals(2048L, ProjectFileLimits.configuredMaxFileSize());
    }
}
