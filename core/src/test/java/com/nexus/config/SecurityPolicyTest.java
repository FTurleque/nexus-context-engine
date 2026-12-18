package com.nexus.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityPolicyTest {

    private static final String STRICT = SecurityPolicy.STRICT_PATH_IO_ENV;
    private static final String PRIVATE = NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE;

    private String previousStrictProperty;
    private String previousPrivateProperty;

    @BeforeEach
    void isolateTheProcessState() {
        previousStrictProperty = System.getProperty(SecurityPolicy.STRICT_PATH_IO_PROPERTY);
        previousPrivateProperty = System.getProperty(NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY);
        System.clearProperty(SecurityPolicy.STRICT_PATH_IO_PROPERTY);
        System.clearProperty(NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY);
        SecurityPolicy.resetForTests();
    }

    @AfterEach
    void restoreTheProcessState() {
        SecurityPolicy.resetForTests();
        restore(SecurityPolicy.STRICT_PATH_IO_PROPERTY, previousStrictProperty);
        restore(NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY, previousPrivateProperty);
    }

    @Test
    void aStrictPostureReplacedByAnotherIsRefusedAndStaysInForce() {
        SecurityPolicy.configure(Map.of(STRICT, "true"));

        Map<String, String> other = Map.of(STRICT, "false");
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> SecurityPolicy.configure(other));

        assertTrue(refused.getMessage().contains(STRICT), refused.getMessage());
        assertFalse(refused.getMessage().contains(PRIVATE), refused.getMessage());
        assertTrue(SecurityPolicy.requireStrictPathIo());
    }

    @Test
    void thePrivateStoragePostureIsCompared() {
        SecurityPolicy.configure(Map.of(PRIVATE, "false"));

        Map<String, String> other = Map.of(PRIVATE, "true");
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> SecurityPolicy.configure(other));

        assertTrue(refused.getMessage().contains(PRIVATE), refused.getMessage());
        assertFalse(SecurityPolicy.requirePrivateStorage());
    }

    @Test
    void theSamePostureIsAcceptedWhateverTheCaseAndSurroundingBlanks() {
        SecurityPolicy.configure(Map.of(STRICT, "true"));

        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, "TRUE")));
        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, " true ")));
        assertTrue(SecurityPolicy.requireStrictPathIo());
    }

    @Test
    void anAbsentAndABlankValueAreEquivalent() {
        SecurityPolicy.configure(Map.of());

        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, "  ")));
        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of()));
    }

    @Test
    void anAbsentAndAnExplicitFalseAreTheSamePosture() {
        SecurityPolicy.configure(Map.of());

        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, "false")));
        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, " FALSE ")));
        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of()));
        assertFalse(SecurityPolicy.requireStrictPathIo());
    }

    @Test
    void anExplicitFalseThenTrueIsStillADifferentPosture() {
        SecurityPolicy.configure(Map.of(STRICT, "false"));

        Map<String, String> strict = Map.of(STRICT, "true");
        Map<String, String> absent = Map.of();

        assertThrows(IllegalStateException.class, () -> SecurityPolicy.configure(strict));
        assertThrows(IllegalStateException.class, () -> SecurityPolicy.requireCompatible(strict));
        assertDoesNotThrow(() -> SecurityPolicy.requireCompatible(absent));
    }

    @Test
    void anInvalidValueIsStillRefusedAtReadingTime() {
        SecurityPolicy.configure(Map.of(STRICT, "maybe"));

        IllegalStateException refused = assertThrows(IllegalStateException.class, SecurityPolicy::requireStrictPathIo);

        assertTrue(refused.getMessage().contains(STRICT));
    }

    @Test
    void resetForTestsAllowsAnotherPosture() {
        SecurityPolicy.configure(Map.of(STRICT, "true"));
        SecurityPolicy.resetForTests();

        assertFalse(SecurityPolicy.requireStrictPathIo());
        assertDoesNotThrow(() -> SecurityPolicy.configure(Map.of(STRICT, "false")));
        assertFalse(SecurityPolicy.requireStrictPathIo());
    }

    private static void restore(String property, String previous) {
        if (previous == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, previous);
        }
    }
}
