package com.nexus.application;

import com.nexus.testsupport.LogCapture;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité OpenSpec {@code operational-logging} : la trace d'une erreur interne est assainie et bornée. */
class InternalFailureTraceTest {

    private static final int LIMIT = com.nexus.config.LogText.MAX_MESSAGE_CODE_POINTS;

    @Test
    void aClientControlledMessageCannotForgeALogLine() throws Exception {
        String forged = "/x\n12:00:00,000 ERROR [c.n.a.InternalFailureTrace] Erreur interne NEXUS io_error [0]";
        try (LogCapture capture = LogCapture.attach(InternalFailureTrace.class)) {
            InternalFailureTrace.Trace trace = InternalFailureTrace.log(
                    System.Logger.Level.ERROR, "io_error", new IOException(forged));

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.SEVERE, entry.getLevel());
            assertTrue(entry.getMessage().contains(trace.correlationId()));
            StringWriter written = new StringWriter();
            entry.getThrown().printStackTrace(new PrintWriter(written));
            assertTrue(written.toString().lines().noneMatch(line -> line.startsWith("12:00:00")), written.toString());
            assertFalse(entry.getThrown().getMessage().contains("\n"));
            assertTrue(entry.getThrown().getMessage().contains("/x?12:00:00,000 ERROR"));
        }
    }

    @Test
    void aMessageOfExactlyTheLimitIsNotTruncated() throws Exception {
        String prefix = "java.io.IOException: ";
        String message = "m".repeat(LIMIT - prefix.length());
        try (LogCapture capture = LogCapture.attach(InternalFailureTrace.class)) {
            InternalFailureTrace.log(System.Logger.Level.ERROR, "io_error", new IOException(message));

            String logged = onlyRecord(capture).getThrown().getMessage();
            assertEquals(LIMIT, logged.length());
            assertEquals(prefix + message, logged);
        }
    }

    @Test
    void aMessageOneCodePointOverTheLimitIsTruncated() throws Exception {
        String prefix = "java.io.IOException: ";
        String message = "m".repeat(LIMIT - prefix.length() + 1);
        try (LogCapture capture = LogCapture.attach(InternalFailureTrace.class)) {
            InternalFailureTrace.log(System.Logger.Level.ERROR, "io_error", new IOException(message));

            String logged = onlyRecord(capture).getThrown().getMessage();
            assertTrue(logged.endsWith(com.nexus.config.LogText.TRUNCATION_MARKER), logged);
            assertEquals(LIMIT + com.nexus.config.LogText.TRUNCATION_MARKER.length(), logged.length());
        }
    }

    @Test
    void aMessageOfOneMegabyteWritesABoundedRecord() throws Exception {
        try (LogCapture capture = LogCapture.attach(InternalFailureTrace.class)) {
            InternalFailureTrace.log(System.Logger.Level.ERROR, "io_error", new IOException("p".repeat(1_000_000)));

            StringWriter written = new StringWriter();
            onlyRecord(capture).getThrown().printStackTrace(new PrintWriter(written));
            assertTrue(written.toString().length() < 20_000, "taille écrite : " + written.toString().length());
        }
    }

    @Test
    void unicodeLineSeparatorsAndBidirectionalControlsAreReplaced() throws Exception {
        try (LogCapture capture = LogCapture.attach(InternalFailureTrace.class)) {
            InternalFailureTrace.log(System.Logger.Level.ERROR, "io_error",
                    new IOException("a\u0085b\u2028c\u2029d\u202Ee\u2066f\r"));

            assertTrue(onlyRecord(capture).getThrown().getMessage().endsWith("a?b?c?d?e?f?"));
        }
    }

    private static LogRecord onlyRecord(LogCapture capture) {
        List<LogRecord> records = capture.records();
        assertEquals(1, records.size());
        return records.getFirst();
    }
}
