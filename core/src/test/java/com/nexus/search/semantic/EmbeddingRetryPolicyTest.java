package com.nexus.search.semantic;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** AUD-PRF-02 : attente croissante, plafonnée, et bornes de la politique de reprise. */
class EmbeddingRetryPolicyTest {

    @Test
    void defaultPolicyAllowsThreeCallsWithAGrowingAndCappedDelay() {
        EmbeddingRetryPolicy policy = EmbeddingRetryPolicy.DEFAULT;

        assertEquals(3, policy.maxAttempts());
        assertEquals(Duration.ofSeconds(2), policy.delayBeforeRetry(1));
        assertEquals(Duration.ofSeconds(4), policy.delayBeforeRetry(2));
        assertEquals(Duration.ofSeconds(8), policy.delayBeforeRetry(3));
        assertEquals(Duration.ofSeconds(10), policy.delayBeforeRetry(4));
        assertEquals(Duration.ofSeconds(10), policy.delayBeforeRetry(1_000));
    }

    @Test
    void delayNeverExceedsTheCapEvenWhenTheGrowthOverflows() {
        EmbeddingRetryPolicy policy = new EmbeddingRetryPolicy(
                5, Duration.ofSeconds(1), 1_000.0d, Duration.ofSeconds(30));

        assertEquals(Duration.ofSeconds(1), policy.delayBeforeRetry(1));
        assertEquals(Duration.ofSeconds(30), policy.delayBeforeRetry(2));
        assertEquals(Duration.ofSeconds(30), policy.delayBeforeRetry(Integer.MAX_VALUE));
    }

    @Test
    void rejectsValuesOutsideTheBounds() {
        Duration second = Duration.ofSeconds(1);
        Duration negative = Duration.ofSeconds(-1);
        Duration two = Duration.ofSeconds(2);
        assertThrows(IllegalArgumentException.class, () -> new EmbeddingRetryPolicy(0, second, 2.0d, second));
        assertThrows(IllegalArgumentException.class,
                () -> new EmbeddingRetryPolicy(3, negative, 2.0d, second));
        assertThrows(IllegalArgumentException.class, () -> new EmbeddingRetryPolicy(3, second, 0.5d, second));
        assertThrows(IllegalArgumentException.class, () -> new EmbeddingRetryPolicy(3, second, Double.NaN, second));
        assertThrows(IllegalArgumentException.class,
                () -> new EmbeddingRetryPolicy(3, two, 2.0d, second));
        assertThrows(IllegalArgumentException.class, () -> EmbeddingRetryPolicy.DEFAULT.delayBeforeRetry(0));
        assertEquals(1, new EmbeddingRetryPolicy(1, second, 1.0d, second).maxAttempts());
        assertEquals(1, EmbeddingRetryPolicy.noRetry().maxAttempts());
    }
}
