package com.nexus.search.semantic;

import java.time.Duration;
import java.util.Objects;

/**
 * Reprise bornée de l'appel d'embedding d'un lot (AUD-PRF-02) : {@code maxAttempts} appels au plus, premier
 * compris, séparés par une attente croissante du {@code factor}, plafonnée à {@code maxDelay}.
 */
record EmbeddingRetryPolicy(int maxAttempts, Duration initialDelay, double factor, Duration maxDelay) {

    /** Trois appels (exemple de l'audit), attentes de 2 s puis 4 s, plafond de 10 s ; aucune source ne les fixe. */
    static final EmbeddingRetryPolicy DEFAULT =
            new EmbeddingRetryPolicy(3, Duration.ofSeconds(2), 2.0d, Duration.ofSeconds(10));

    EmbeddingRetryPolicy {
        Objects.requireNonNull(initialDelay, "initialDelay");
        Objects.requireNonNull(maxDelay, "maxDelay");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts doit être supérieur ou égal à 1");
        }
        if (initialDelay.isNegative()) {
            throw new IllegalArgumentException("initialDelay ne peut pas être négatif");
        }
        if (Double.isNaN(factor) || factor < 1.0d || Double.isInfinite(factor)) {
            throw new IllegalArgumentException("factor doit être un nombre fini supérieur ou égal à 1");
        }
        if (maxDelay.compareTo(initialDelay) < 0) {
            throw new IllegalArgumentException("maxDelay doit être supérieur ou égal à initialDelay");
        }
    }

    /** Une seule tentative. */
    static EmbeddingRetryPolicy noRetry() {
        return new EmbeddingRetryPolicy(1, Duration.ZERO, 1.0d, Duration.ZERO);
    }

    /** Attente avant la reprise {@code retry} (1 pour la première), plafonnée. */
    Duration delayBeforeRetry(int retry) {
        if (retry < 1) {
            throw new IllegalArgumentException("retry doit être supérieur ou égal à 1");
        }
        double nanos = initialDelay.toNanos() * Math.pow(factor, retry - 1.0d);
        return nanos >= maxDelay.toNanos() ? maxDelay : Duration.ofNanos((long) nanos);
    }

    /** Attente entre deux appels, interruptible. */
    @FunctionalInterface
    interface Pause {
        void pause(Duration delay) throws InterruptedException;

        static Pause sleeping() {
            return Thread::sleep;
        }
    }
}
