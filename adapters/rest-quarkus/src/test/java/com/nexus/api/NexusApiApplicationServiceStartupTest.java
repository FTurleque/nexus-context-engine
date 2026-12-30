package com.nexus.api;

import com.nexus.config.LogText;
import io.quarkus.runtime.Startup;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.InvalidPathException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NexusApiApplicationServiceStartupTest {

    private static final String PREFIX = "NEXUS REST ne démarre pas : ";

    @Test
    void theApplicationIsOpenedAtStartupAfterTheExposureGuard() {
        Startup service = NexusApiApplicationService.class.getAnnotation(Startup.class);
        Startup guard = NexusRestExposureGuard.class.getAnnotation(Startup.class);

        assertNotNull(service);
        assertTrue(service.value() > guard.value());
    }

    @Test
    void anOutOfBoundsSettingIsNamed() {
        IllegalStateException error = failureOf(new IllegalArgumentException(
                "NEXUS_FEDERATION_TIMEOUT_SECONDS doit être compris entre 1 et 600 secondes"));

        assertEquals(PREFIX + "NEXUS_FEDERATION_TIMEOUT_SECONDS doit être compris entre 1 et 600 secondes",
                error.getMessage());
    }

    @Test
    void anInvalidUrlNeverEchoesItsValue() {
        IllegalStateException error = failureOf(assertThrows(IllegalArgumentException.class,
                () -> URI.create("http://user:FAKE secret@ollama.invalid")));

        assertTrue(error.getMessage().contains("NEXUS_OLLAMA_BASE_URL"));
        assertNoTrace(error, "FAKE");
        assertNoTrace(error, "ollama.invalid");
    }

    @Test
    void pathsAreCutFromTheMessageAndItsCauses() {
        IllegalStateException unix = failureOf(new IllegalStateException(
                "Répertoire refusé : /home/FAKE user/nexus", new IOException("/home/FAKE user/nexus")));
        IllegalStateException windows = failureOf(new IllegalArgumentException(
                "Commande introuvable : C:\\Users\\FAKE\\jdtls.bat"));

        assertEquals(PREFIX + "Répertoire refusé : <masqué>", unix.getMessage());
        assertEquals(PREFIX + "Commande introuvable : <masqué>", windows.getMessage());
        assertNoTrace(unix, "FAKE");
        assertNoTrace(windows, "FAKE");
    }

    @Test
    void everyFormOfLocationIsCut() {
        for (String location : new String[] {
                "http://FAKE@host", "~/FAKE", "(/FAKE)", "\\\\FAKE\\share", "D:/FAKE", "relatif/FAKE/nexus"}) {
            assertEquals(PREFIX + "Refus de <masqué>",
                    failureOf(new IllegalArgumentException("Refus de " + location)).getMessage(), location);
        }
    }

    @Test
    void anOrdinarySlashKeepsTheConfigurationMessageWhole() {
        String message = "NEXUS_FAKE_URL doit être une URL HTTP/HTTPS et/ou locale, voir /";

        assertEquals(PREFIX + message, failureOf(new IllegalArgumentException(message)).getMessage());
    }

    @Test
    void anInvalidPathIsNeverEchoed() {
        IllegalStateException error = failureOf(new InvalidPathException("FAKE nexus", "Illegal char"));

        assertTrue(error.getMessage().contains("InvalidPathException"));
        assertNoTrace(error, "FAKE");
    }

    @Test
    void aStorageFailureKeepsOnlyTheExceptionType() {
        IllegalStateException error = failureOf(new IOException("C:\\FAKE\\nexus.db"));

        assertTrue(error.getMessage().contains("IOException"));
        assertTrue(error.getMessage().contains("NEXUS_HOME"));
        assertEquals("java.io.IOException", error.getCause().getMessage());
        assertNoTrace(error, "FAKE");
    }

    @Test
    void controlCharactersAreReplacedAndTheMessageIsBounded() {
        String atLimit = "x".repeat(LogText.MAX_MESSAGE_CODE_POINTS);

        assertEquals(PREFIX + "a?b", failureOf(new IllegalArgumentException("a\nb")).getMessage());
        assertEquals(PREFIX + atLimit, failureOf(new IllegalArgumentException(atLimit)).getMessage());
        assertEquals(PREFIX + atLimit + LogText.TRUNCATION_MARKER,
                failureOf(new IllegalArgumentException(atLimit + "x")).getMessage());
    }

    private static IllegalStateException failureOf(Exception failure) {
        return assertThrows(IllegalStateException.class, () -> NexusApiApplicationService.initializeApplication(() -> {
            if (failure instanceof IOException io) {
                throw io;
            }
            throw (RuntimeException) failure;
        }));
    }

    private static void assertNoTrace(Throwable failure, String forbidden) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            assertFalse(current.toString().contains(forbidden), current.toString());
        }
    }
}
