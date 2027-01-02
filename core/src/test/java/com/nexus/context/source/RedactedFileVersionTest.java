package com.nexus.context.source;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedactedFileVersionTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "a = 1\npassword=FAKE1\nb = 2\n",
            "a = 1\r\npassword=FAKE1\r\nb = 2\r\n",
            "a = 1\npassword=FAKE1"})
    void keepsLinesAndLineEndings(String text) {
        String redacted = new String(
                RedactedFileVersion.redact(text.getBytes(StandardCharsets.UTF_8)).orElseThrow(), StandardCharsets.UTF_8);

        assertEquals(text.replace("FAKE1", "[REDACTED]"), redacted);
    }

    @Test
    void keepsTheEncodingOfTheFile() {
        byte[] latin = "# clé\npassword=FAKE1\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] marked = ('\uFEFF' + "password=FAKE1\n").getBytes(StandardCharsets.UTF_8);

        assertEquals("# clé\npassword=[REDACTED]\n",
                new String(RedactedFileVersion.redact(latin).orElseThrow(), StandardCharsets.ISO_8859_1));
        assertEquals('\uFEFF' + "password=[REDACTED]\n",
                new String(RedactedFileVersion.redact(marked).orElseThrow(), StandardCharsets.UTF_8));
    }

    @Test
    void refusesBinaryAndOversizedContentWithoutAnyExcerpt() {
        byte[] binary = {'a', 0, 'b'};
        byte[] oversized = ("password=" + "F".repeat(4_097) + "\n").getBytes(StandardCharsets.UTF_8);

        assertTrue(RedactedFileVersion.redact(binary).isEmpty());
        assertTrue(RedactedFileVersion.redact(oversized).isEmpty());
    }
}
