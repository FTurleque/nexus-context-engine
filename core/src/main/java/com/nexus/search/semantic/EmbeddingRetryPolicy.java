package com.nexus.search.semantic;

import java.time.Duration;
import java.util.Objects;

/**
 * Reprise bornée de l'appel d'embedding d'un lot pendant l'indexation (AUD-PRF-02) : au plus
 * {@code maxAttempts} appels au total, séparés par une attente qui croît du {@code factor} à chaque reprise
 * et qui ne dépasse jamais {@code maxDelay}. Seule {@link EmbeddingProviderUnavailableException} est reprise.
 *
 * @param maxAttempts  nombre total d'appels d'un lot, premier appel compris (au moins 1)
 * @param initialDelay attente avant la première reprise
 * @param factor       facteur de croissance de l'attente (au moins 1)
 * @param maxDelay     plafond de l'attente (au moins {@code initialDelay})
 */
record EmbeddingRetryPolicy(int maxAttempts, Duration initialDelay, double factor, Duration maxDelay) {

    /**
     * Valeurs par défaut : trois appels, comme l'exemple de l'audit ; 2 s puis 4 s d'attente, plafonnées à
     * 10 s. Aucune source ne fixe l'attente : elle laisse à Ollama le temps de décharger un modèle ou de
     * finir une requête, sans tenir le verrou du projet plus de quelques secondes au-delà des délais d'appel.
     */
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

    /** Une seule tentative, sans reprise. */
    static EmbeddingRetryPolicy noRetry() {
        return new EmbeddingRetryPolicy(1, Duration.ZERO, 1.0d, Duration.ZERO);
    }

    /** Attente avant la reprise numéro {@code retry} (1 pour la première), plafonnée à {@code maxDelay}. */
    Duration delayBeforeRetry(int retry) {
        if (retry < 1) {
            throw new IllegalArgumentException("retry doit être supérieur ou égal à 1");
        }
        double nanos = initialDelay.toNanos() * Math.pow(factor, retry - 1.0d);
        return nanos >= maxDelay.toNanos() ? maxDelay : Duration.ofNanos((long) nanos);
    }

    /** Attente entre deux appels ; interruptible, pour que les tests n'attendent pas réellement. */
    @FunctionalInterface
    interface Pause {
        void pause(Duration delay) throws InterruptedException;

        /** Attente réelle du fil courant. */
        static Pause sleeping() {
            return Thread::sleep;
        }
    }
}
