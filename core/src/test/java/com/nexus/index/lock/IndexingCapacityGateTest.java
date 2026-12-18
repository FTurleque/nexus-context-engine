package com.nexus.index.lock;

import com.nexus.index.IndexingCapacityExceededException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexingCapacityGateTest {

    @AfterEach
    void resetProcessState() {
        IndexingCapacityGate.resetForTests();
    }

    @Test
    void rejectsImmediatelyWhenCapacityIsExhaustedAndReleasesPermit() {
        IndexingCapacityGate gate = new IndexingCapacityGate(1);

        try (IndexingCapacityGate.Permit ignored = gate.acquire()) {
            IndexingCapacityExceededException exception = assertThrows(
                    IndexingCapacityExceededException.class,
                    gate::acquire);
            assertEquals(1, exception.limit());
        }

        assertDoesNotThrow(() -> {
            try (IndexingCapacityGate.Permit ignored = gate.acquire()) {
                // Permit is available again after close.
            }
        });
    }

    @Test
    void rejectsInvalidConfiguredLimits() {
        assertThrows(IllegalArgumentException.class, () -> new IndexingCapacityGate(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new IndexingCapacityGate(IndexingCapacityGate.MAX_CONFIGURED_CONCURRENT_INDEXING + 1));
    }

    @Test
    void aDifferentLimitIsRefusedWithoutConsumingAPermitAndTheExistingBudgetStaysInForce() {
        IndexingCapacityGate.resetForTests();
        try (IndexingCapacityGate.Permit ignoredFirst = IndexingCapacityGate.acquireShared(2)) {
            IllegalStateException refused = assertThrows(
                    IllegalStateException.class, () -> IndexingCapacityGate.acquireShared(4));
            assertTrue(refused.getMessage().contains(IndexingCapacityGate.MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE),
                    refused.getMessage());

            // Un seul permis est pris : le second est encore disponible, le troisième est refusé par la limite 2.
            try (IndexingCapacityGate.Permit ignoredSecond = IndexingCapacityGate.acquireShared(2)) {
                assertThrows(IndexingCapacityExceededException.class, () -> IndexingCapacityGate.acquireShared(2));
            }
        }
    }

    @Test
    void theSameLimitFollowsTheExistingBudget() {
        IndexingCapacityGate.resetForTests();
        try (IndexingCapacityGate.Permit ignored = IndexingCapacityGate.acquireShared(1)) {
            IndexingCapacityExceededException exhausted = assertThrows(
                    IndexingCapacityExceededException.class, () -> IndexingCapacityGate.acquireShared(1));
            assertEquals(1, exhausted.limit());
        }
        assertDoesNotThrow(() -> IndexingCapacityGate.acquireShared(1).close());
    }

    @Test
    void resetForTestsAllowsAnotherLimit() {
        IndexingCapacityGate.resetForTests();
        IndexingCapacityGate.acquireShared(2).close();
        IndexingCapacityGate.resetForTests();

        assertDoesNotThrow(() -> IndexingCapacityGate.acquireShared(4).close());
    }
}
