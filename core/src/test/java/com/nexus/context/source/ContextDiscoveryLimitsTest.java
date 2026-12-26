package com.nexus.context.source;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextDiscoveryLimitsTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void acceptsExactBoundariesAndRejectsNPlusOne() {
        ContextDiscoveryBudget budget = new ContextDiscoveryLimits(2, 2, 10, 10_000).newBudget();

        assertDoesNotThrow(() -> budget.visit(Path.of("a")));
        assertDoesNotThrow(() -> budget.visit(Path.of("b")));
        assertThrows(ContextDiscoveryLimitExceededException.class, () -> budget.visit(Path.of("c")));

        ContextDiscoveryBudget candidates = new ContextDiscoveryLimits(10, 2, 10, 10_000).newBudget();
        assertDoesNotThrow(() -> candidates.candidate(Path.of("a")));
        assertDoesNotThrow(() -> candidates.candidate(Path.of("b")));
        assertThrows(ContextDiscoveryLimitExceededException.class, () -> candidates.candidate(Path.of("c")));

        ContextDiscoveryBudget bytes = new ContextDiscoveryLimits(10, 10, 10, 10_000).newBudget();
        assertDoesNotThrow(() -> bytes.bytes(Path.of("a"), 4));
        assertDoesNotThrow(() -> bytes.bytes(Path.of("b"), 6));
        assertThrows(ContextDiscoveryLimitExceededException.class, () -> bytes.bytes(Path.of("c"), 1));
    }

    @Test
    void chargesExactlyTheBytesPhysicallyRead() throws Exception {
        Path file = temporaryDirectory.resolve("instruction.md");
        Files.writeString(file, "abcd");
        ContextDiscoveryBudget budget = new ContextDiscoveryLimits(10, 10, 4, 10_000).newBudget();

        assertEquals("abcd", budget.readTextNoFollow(file));
        assertEquals(4L, budget.snapshot().cumulativeBytes());
    }

    @Test
    void rejectsContentThatExceedsTheRemainingBudgetAtReadTime() throws Exception {
        Path file = temporaryDirectory.resolve("growing-instruction.md");
        Files.writeString(file, "abcde");
        ContextDiscoveryBudget budget = new ContextDiscoveryLimits(10, 10, 4, 10_000).newBudget();

        assertThrows(ContextDiscoveryLimitExceededException.class, () -> budget.readTextNoFollow(file));
        assertTrue(budget.snapshot().cumulativeBytes() <= 4L);
    }

    @Test
    void theDeadlineCountsOnlyTheTimeSpentOutsideSuspensions() throws Exception {
        AtomicLong nanos = new AtomicLong(Long.MAX_VALUE - 10);
        ContextDiscoveryBudget budget =
                new ContextDiscoveryBudget(new ContextDiscoveryLimits(10, 10, 10, 100), nanos::get);

        nanos.addAndGet(60_000_000L);
        try (var outer = budget.pause()) {
            nanos.addAndGet(5_000_000_000L);
            try (var inner = budget.pause()) {
                nanos.addAndGet(5_000_000_000L);
            }
            nanos.addAndGet(5_000_000_000L);
            assertEquals(60L, budget.snapshot().elapsedMillis());
        }
        nanos.addAndGet(40_000_000L);
        budget.visit(Path.of("a"));
        assertEquals(100L, budget.snapshot().elapsedMillis());

        nanos.addAndGet(1L);
        assertThrows(ContextDiscoveryLimitExceededException.class, () -> budget.visit(Path.of("b")));
    }

    @Test
    void refusesBinaryContentAndReportsItOnceWithoutAnAbsolutePath() throws Exception {
        Path file = temporaryDirectory.resolve("AGENTS.md");
        Files.write(file, new byte[] {'a', 0, 'b'});
        ContextDiscoveryBudget budget = new ContextDiscoveryLimits(10, 10, 100, 10_000).newBudget();

        assertThrows(IOException.class, () -> budget.readTextNoFollow(file));
        assertTrue(budget.readTextOrRefuse(temporaryDirectory, file).isEmpty());
        assertTrue(budget.readTextOrRefuse(temporaryDirectory, file).isEmpty());

        List<String> refusals = budget.drainRefusals();
        assertEquals(1, refusals.size(), refusals.toString());
        assertTrue(refusals.getFirst().contains("CONTEXT_READ_REFUSED"), refusals.toString());
        assertTrue(refusals.getFirst().contains("AGENTS.md"), refusals.toString());
        assertFalse(refusals.getFirst().contains(temporaryDirectory.toString()), refusals.toString());
        assertEquals(List.of(), budget.drainRefusals());
    }

    @Test
    void anExhaustedBudgetIsNeverReportedAsARefusal() throws Exception {
        Path file = temporaryDirectory.resolve("AGENTS.md");
        Files.writeString(file, "abcde");
        ContextDiscoveryBudget budget = new ContextDiscoveryLimits(10, 10, 4, 10_000).newBudget();

        assertThrows(ContextDiscoveryLimitExceededException.class,
                () -> budget.readTextOrRefuse(temporaryDirectory, file));
    }

    @Test
    void readsEnvironmentOverridesAndFailsClosedOnInvalidConfiguration() {
        ContextDiscoveryLimits limits = ContextDiscoveryLimits.from(Map.of(
                ContextDiscoveryLimits.ENV_MAX_VISITED_ENTRIES, "123",
                ContextDiscoveryLimits.ENV_MAX_CANDIDATES, "45",
                ContextDiscoveryLimits.ENV_MAX_BYTES, "6789",
                ContextDiscoveryLimits.ENV_MAX_MILLIS, "9876"));

        assertEquals(123, limits.maxVisitedEntries());
        assertEquals(45, limits.maxCandidateResources());
        assertEquals(6789, limits.maxCumulativeBytes());
        assertEquals(9876, limits.maxElapsedMillis());

        Map<String, String> zeroVisitedEntries = Map.of(
                ContextDiscoveryLimits.ENV_MAX_VISITED_ENTRIES, "0");
        assertThrows(IllegalArgumentException.class, () -> ContextDiscoveryLimits.from(zeroVisitedEntries));

        Map<String, String> invalidByteLimit = Map.of(
                ContextDiscoveryLimits.ENV_MAX_BYTES, "not-a-number");
        assertThrows(IllegalArgumentException.class, () -> ContextDiscoveryLimits.from(invalidByteLimit));
    }
}
