package com.nexus.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité OpenSpec {@code operational-logging} : le texte journalisé ne forge pas de ligne et reste borné. */
class LogTextTest {

    private static final int LIMIT = LogText.MAX_MESSAGE_CODE_POINTS;

    @Test
    void aMessageOfExactlyTheLimitIsKeptWhole() {
        String message = "a".repeat(LIMIT);

        assertEquals(message, LogText.sanitize(message, LIMIT));
    }

    @Test
    void aMessageOneCodePointOverTheLimitIsTruncatedWithAMarker() {
        String message = "a".repeat(LIMIT + 1);

        String result = LogText.sanitize(message, LIMIT);

        assertEquals("a".repeat(LIMIT) + LogText.TRUNCATION_MARKER, result);
    }

    @Test
    void aMessageOfOneMegabyteIsBounded() {
        String result = LogText.sanitize("x".repeat(1_000_000), LIMIT);

        assertEquals(LIMIT + LogText.TRUNCATION_MARKER.length(), result.length());
    }

    @Test
    void supplementaryCharactersCountAsOneCodePointAndAreNeverSplit() {
        String emoji = new String(Character.toChars(0x1F600));
        String atLimit = emoji.repeat(LIMIT);

        assertEquals(atLimit, LogText.sanitize(atLimit, LIMIT));
        assertEquals(atLimit + LogText.TRUNCATION_MARKER, LogText.sanitize(atLimit + emoji, LIMIT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\r", "\n", "\u0085", "\u2028", "\u2029", "\u001b", "\u0000", "\u202A", "\u202B",
            "\u202C", "\u202D", "\u202E", "\u2066", "\u2067", "\u2068", "\u2069", "\u200E", "\u200F", "\u061C"})
    void lineAndBidirectionalControlsAreReplaced(String control) {
        String result = LogText.sanitize("avant" + control + "après", LIMIT);

        assertEquals("avant?après", result);
    }

    @Test
    void anAbsentValueIsRenderedAsNull() {
        assertEquals("null", LogText.sanitize(null, LIMIT));
    }

    @Test
    void aNonPositiveLimitIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> LogText.sanitize("a", 0));
    }

    @Test
    void aSanitizedFailureKeepsTheClassNameTheStackAndLeavesTheOriginalUntouched() {
        IOException original = new IOException("racine : C:\\projets\\démo");

        Throwable copy = LogText.sanitized(original);

        assertNotSame(original, copy);
        assertEquals("java.io.IOException: racine : C:\\projets\\démo", copy.toString());
        assertArrayEquals(original.getStackTrace(), copy.getStackTrace());
        assertEquals("racine : C:\\projets\\démo", original.getMessage());
    }

    @Test
    void aForgedLogLineInAMessageNeverAppearsAsASeparateLineOfTheStackTrace() {
        IOException original = new IOException(
                "/x\n12:00:00,000 ERROR [c.n.a.InternalFailureTrace] Erreur interne NEXUS io_error [0]\u2028suite");

        StringWriter written = new StringWriter();
        LogText.sanitized(original).printStackTrace(new PrintWriter(written));

        String firstLine = written.toString().lines().findFirst().orElseThrow();
        assertTrue(firstLine.startsWith("java.io.IOException: /x?12:00:00,000 ERROR"), firstLine);
        assertTrue(written.toString().lines().noneMatch(line -> line.startsWith("12:00:00")), written.toString());
    }

    @Test
    void theMessageOfACauseIsSanitizedAndBoundedToo() {
        RuntimeException original = new RuntimeException("externe",
                new IOException("corps\nforgé " + "y".repeat(2_000)));

        Throwable copy = LogText.sanitized(original);

        Throwable cause = copy.getCause();
        assertFalse(cause.getMessage().contains("\n"));
        assertTrue(cause.getMessage().endsWith(LogText.TRUNCATION_MARKER), cause.getMessage());
        assertEquals("java.io.IOException: ".length() + "corps?forgé ".length(),
                cause.getMessage().indexOf('y'));
    }

    @Test
    void theCauseChainIsWalkedUpToTheBoundedDepth() {
        Throwable chain = new IllegalStateException("fond");
        for (int level = 0; level < 50; level++) {
            chain = new IllegalStateException("niveau " + level, chain);
        }

        Throwable copy = LogText.sanitized(chain);

        int depth = 0;
        for (Throwable current = copy; current != null; current = current.getCause()) {
            depth++;
        }
        assertEquals(LogText.MAX_CAUSE_DEPTH, depth);
    }

    @Test
    void aSelfReferencingCauseDoesNotLoop() {
        Throwable first = new RuntimeException("a");
        Throwable second = new RuntimeException("b", first);
        first.initCause(second);

        Throwable copy = LogText.sanitized(first);

        int depth = 0;
        for (Throwable current = copy; current != null; current = current.getCause()) {
            depth++;
        }
        assertEquals(LogText.MAX_CAUSE_DEPTH, depth);
    }
}
