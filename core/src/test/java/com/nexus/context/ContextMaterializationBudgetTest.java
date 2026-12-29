package com.nexus.context;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContextMaterializationBudgetTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void acceptsAFileThatExactlyFitsTheCumulativeBudget() throws Exception {
        Path file = temporaryDirectory.resolve("exact.txt");
        Files.writeString(file, "12345");
        ContextMaterializationBudget budget = new ContextMaterializationLimits(5L).newBudget();

        assertEquals("12345", budget.readTextNoFollow(file));
        assertEquals(1, budget.snapshot().openedFiles());
        assertEquals(5L, budget.snapshot().cumulativeBytes());
        assertEquals(0L, budget.snapshot().remainingBytes());
    }

    @Test
    void rejectsTheFirstByteBeyondTheSharedCumulativeBudget() throws Exception {
        Path file = temporaryDirectory.resolve("overflow.txt");
        Files.writeString(file, "123456");
        ContextMaterializationBudget budget = new ContextMaterializationLimits(5L).newBudget();

        assertThrows(ContextMaterializationLimitExceededException.class, () -> budget.readTextNoFollow(file));
        assertEquals(1, budget.snapshot().openedFiles());
        assertEquals(5L, budget.snapshot().cumulativeBytes());
        assertEquals(0L, budget.snapshot().remainingBytes());
    }

    @Test
    void rejectsAdditionalPhysicalFileOpensEvenWhenFilesAreEmpty() throws Exception {
        Path first = temporaryDirectory.resolve("first.txt");
        Path second = temporaryDirectory.resolve("second.txt");
        Files.writeString(first, "");
        Files.writeString(second, "");
        ContextMaterializationBudget budget = new ContextMaterializationLimits(1024L, 1, 1_000L).newBudget();

        assertEquals("", budget.readTextNoFollow(first));
        assertThrows(ContextMaterializationLimitExceededException.class, () -> budget.readTextNoFollow(second));
        assertEquals(1, budget.snapshot().openedFiles());
        assertEquals(0, budget.snapshot().remainingFiles());
        assertEquals(0L, budget.snapshot().cumulativeBytes());
    }

    @Test
    void rejectsWorkAfterTheMaterializationDeadlineBeforeOpeningTheFile() throws Exception {
        Path file = temporaryDirectory.resolve("deadline.txt");
        Files.writeString(file, "content");
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1024L, 10, 5L),
                clock::get);
        clock.addAndGet(5_000_000L);

        assertThrows(ContextMaterializationLimitExceededException.class, () -> budget.readTextNoFollow(file));
        assertEquals(0, budget.snapshot().openedFiles());
        assertEquals(5L, budget.snapshot().elapsedMillis());
        assertEquals(0L, budget.snapshot().remainingDurationMillis());
    }

    @Test
    void theSuspendedTimeDoesNotCountUpToTheExactDeadline() throws Exception {
        Path file = temporaryDirectory.resolve("suspended.txt");
        Files.writeString(file, "content");
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1024L, 10, 30_000L), clock::get);
        try (var search = budget.pause()) {
            clock.addAndGet(31_000_000_000L);
            try (var nested = budget.pause()) {
                clock.addAndGet(1_000_000_000L);
            }
            clock.addAndGet(1_000_000_000L);
            assertEquals(0L, budget.elapsedMillis(), "la suspension imbriquée ne relance pas l'horloge");
        }
        assertEquals(0L, budget.snapshot().elapsedMillis());

        clock.addAndGet(29_999_000_000L);
        assertEquals("content", budget.readTextNoFollow(file));
        assertEquals(1L, budget.snapshot().remainingDurationMillis());

        clock.addAndGet(1_000_000L);
        assertThrows(ContextMaterializationLimitExceededException.class, () -> budget.readTextNoFollow(file));
        assertEquals(1, budget.snapshot().openedFiles());
        assertEquals(30_000L, budget.snapshot().elapsedMillis());
    }

    @Test
    void rejectsConfiguredLimitsAboveTheSecurityCeiling() {
        ContextMaterializationLimits configured = ContextMaterializationLimits.from(Map.of(
                ContextMaterializationLimits.MAX_CUMULATIVE_BYTES_ENVIRONMENT_VARIABLE, "64",
                ContextMaterializationLimits.MAX_OPENED_FILES_ENVIRONMENT_VARIABLE, "64",
                ContextMaterializationLimits.MAX_DURATION_MILLIS_ENVIRONMENT_VARIABLE, "64"));
        assertEquals(new ContextMaterializationLimits(64L, 64, 64L), configured);

        ContextMaterializationLimits ceiling = ContextMaterializationLimits.from(Map.of(
                ContextMaterializationLimits.MAX_CUMULATIVE_BYTES_ENVIRONMENT_VARIABLE,
                Long.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_CUMULATIVE_BYTES),
                ContextMaterializationLimits.MAX_OPENED_FILES_ENVIRONMENT_VARIABLE,
                Integer.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_OPENED_FILES),
                ContextMaterializationLimits.MAX_DURATION_MILLIS_ENVIRONMENT_VARIABLE,
                Long.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_DURATION_MILLIS)));
        assertEquals(ContextMaterializationLimits.MAX_CONFIGURABLE_CUMULATIVE_BYTES, ceiling.maxCumulativeBytes());

        IllegalArgumentException bytes = assertThrows(
                IllegalArgumentException.class,
                () -> ContextMaterializationLimits.from(Map.of(
                        ContextMaterializationLimits.MAX_CUMULATIVE_BYTES_ENVIRONMENT_VARIABLE,
                        Long.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_CUMULATIVE_BYTES + 1L))));
        assertEquals(ContextMaterializationLimits.MAX_CUMULATIVE_BYTES_ENVIRONMENT_VARIABLE
                + " doit être compris entre 1 et " + ContextMaterializationLimits.MAX_CONFIGURABLE_CUMULATIVE_BYTES
                + " octets", bytes.getMessage());
        assertThrows(
                IllegalArgumentException.class,
                () -> ContextMaterializationLimits.from(Map.of(
                        ContextMaterializationLimits.MAX_OPENED_FILES_ENVIRONMENT_VARIABLE,
                        Integer.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_OPENED_FILES + 1))));
        assertThrows(
                IllegalArgumentException.class,
                () -> ContextMaterializationLimits.from(Map.of(
                        ContextMaterializationLimits.MAX_DURATION_MILLIS_ENVIRONMENT_VARIABLE,
                        Long.toString(ContextMaterializationLimits.MAX_CONFIGURABLE_DURATION_MILLIS + 1L))));
    }

    @Test
    void theRefusedDurationIsNamedInFrench() {
        IllegalArgumentException refusal = assertThrows(
                IllegalArgumentException.class, () -> new ContextMaterializationLimits(1L, 1, 0L));

        assertEquals("maxDurationMillis doit être compris entre 1 et "
                + ContextMaterializationLimits.MAX_CONFIGURABLE_DURATION_MILLIS + " millisecondes", refusal.getMessage());
    }

    @Test
    void absentOrBlankVariablesKeepTheDefaults() {
        assertEquals(ContextMaterializationLimits.defaults(), ContextMaterializationLimits.from(Map.of()));
        assertEquals(ContextMaterializationLimits.defaults(), ContextMaterializationLimits.from(Map.of(
                ContextMaterializationLimits.MAX_OPENED_FILES_ENVIRONMENT_VARIABLE, " ")));
    }
}
