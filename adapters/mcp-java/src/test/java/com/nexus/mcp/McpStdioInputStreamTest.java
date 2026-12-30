package com.nexus.mcp;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpStdioInputStreamTest {

    @Test
    void acceptsMultipleFramesBeyondTheCumulativeLimit() throws Exception {
        byte[] payload = "1234\n5678\n".getBytes(StandardCharsets.UTF_8);
        AtomicInteger terminalSignals = new AtomicInteger();
        try (McpStdioInputStream input = new McpStdioInputStream(
                new ByteArrayInputStream(payload), 4, frame -> true, terminalSignals::incrementAndGet)) {
            assertArrayEquals(payload, input.readAllBytes());
        }
        assertEquals(1, terminalSignals.get());
    }

    @Test
    void rejectsOneOversizedFrameAndSignalsTermination() throws Exception {
        byte[] payload = "12345\n".getBytes(StandardCharsets.UTF_8);
        AtomicInteger terminalSignals = new AtomicInteger();
        try (McpStdioInputStream input = new McpStdioInputStream(
                new ByteArrayInputStream(payload), 4, frame -> true, terminalSignals::incrementAndGet)) {
            IOException failure = assertThrows(IOException.class, input::readAllBytes);
            assertTrue(failure.getMessage().contains("maximum 4 octets"));
        }
        assertEquals(1, terminalSignals.get());
    }

    @Test
    void aFrameAtTheLimitIsAcceptedAndARefusedFrameIsSkipped() throws Exception {
        byte[] payload = "1234\nno\n56\r\n78".getBytes(StandardCharsets.UTF_8);
        try (McpStdioInputStream input = new McpStdioInputStream(
                new ByteArrayInputStream(payload), 4, frame -> frame[0] != 'n', () -> { })) {
            assertEquals("1234\n56 \n78\n", new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void readsOneFrameAtATimeWithoutWaitingForTheNext() throws Exception {
        try (McpStdioInputStream input = new McpStdioInputStream(
                new ByteArrayInputStream("12\n34\n".getBytes(StandardCharsets.UTF_8)), 4, frame -> true, () -> { })) {
            assertEquals('1', input.read());
            assertEquals(2, input.available());
            assertEquals(0, input.read(new byte[8], 0, 0));
            assertEquals(2, input.read(new byte[8], 0, 8));
            assertEquals(0, input.available());
        }
    }

    @Test
    void signalsTerminationWhenReadingAFrameFails() throws Exception {
        for (Throwable failure : new Throwable[] {new IllegalStateException("panne"), new StackOverflowError()}) {
            AtomicInteger terminalSignals = new AtomicInteger();
            try (McpStdioInputStream input = new McpStdioInputStream(
                    new ByteArrayInputStream(new byte[] {'1', '\n'}), 4, frame -> {
                        if (failure instanceof Error error) {
                            throw error;
                        }
                        throw (RuntimeException) failure;
                    }, terminalSignals::incrementAndGet)) {
                assertThrows(failure.getClass(), input::read);
            }
            assertEquals(1, terminalSignals.get());
        }
    }

    @Test
    void signalsEndOfInputOnlyOnce() throws Exception {
        AtomicInteger terminalSignals = new AtomicInteger();
        try (McpStdioInputStream input = new McpStdioInputStream(
                new ByteArrayInputStream(new byte[0]), 8, frame -> true, terminalSignals::incrementAndGet)) {
            assertEquals(-1, input.read());
            assertEquals(-1, input.read());
        }
        assertEquals(1, terminalSignals.get());
    }
}
