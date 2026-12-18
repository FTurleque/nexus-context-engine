package com.nexus.index.lock;

import com.nexus.index.IndexingCapacityExceededException;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Semaphore;

/** Process-wide non-blocking concurrency budget for expensive project indexing runs. */
final class IndexingCapacityGate {

    static final String MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE = "NEXUS_MAX_CONCURRENT_INDEXING";
    static final int DEFAULT_MAX_CONCURRENT_INDEXING = 2;
    static final int MAX_CONFIGURED_CONCURRENT_INDEXING = 16;

    private static volatile IndexingCapacityGate shared;

    private final int limit;
    private final Semaphore capacity;

    IndexingCapacityGate(int limit) {
        if (limit <= 0 || limit > MAX_CONFIGURED_CONCURRENT_INDEXING) {
            throw new IllegalArgumentException(
                    "maxConcurrentIndexing doit être compris entre 1 et " + MAX_CONFIGURED_CONCURRENT_INDEXING);
        }
        this.limit = limit;
        this.capacity = new Semaphore(limit, true);
    }

    /**
     * Acquiert un permis du budget partagé par le processus. Le premier appel fixe la limite du
     * sémaphore ; la composition root passe la même valeur résolue pour tout le processus.
     *
     * @throws IllegalStateException si le budget existe déjà avec une autre limite : aucun permis n'est
     *         consommé et le budget existant reste en vigueur
     */
    static Permit acquireShared(int configuredLimit) {
        return shared(configuredLimit).acquire();
    }

    /**
     * Vérifie, sans créer le budget ni consommer de permis, que {@code configuredLimit} est valable
     * pour ce processus : dans la plage autorisée et identique à la limite déjà installée.
     *
     * @throws IllegalArgumentException si la limite est hors de 1 à {@value #MAX_CONFIGURED_CONCURRENT_INDEXING}
     * @throws IllegalStateException si le budget existe déjà avec une autre limite
     */
    static void requireCompatible(int configuredLimit) {
        if (configuredLimit <= 0 || configuredLimit > MAX_CONFIGURED_CONCURRENT_INDEXING) {
            throw new IllegalArgumentException(
                    "maxConcurrentIndexing doit être compris entre 1 et " + MAX_CONFIGURED_CONCURRENT_INDEXING);
        }
        IndexingCapacityGate current = shared;
        if (current != null) {
            current.requireSameLimit(configuredLimit);
        }
    }

    /** Supprime le budget du processus. Réservé aux tests : aucun code de production ne l'appelle. */
    static void resetForTests() {
        synchronized (IndexingCapacityGate.class) {
            shared = null;
        }
    }

    Permit acquire() {
        if (!capacity.tryAcquire()) {
            throw new IndexingCapacityExceededException(limit);
        }
        return new Permit(capacity);
    }

    private static IndexingCapacityGate shared(int configuredLimit) {
        IndexingCapacityGate current = shared;
        if (current == null) {
            synchronized (IndexingCapacityGate.class) {
                if (shared == null) {
                    shared = new IndexingCapacityGate(configuredLimit);
                }
                current = shared;
            }
        }
        current.requireSameLimit(configuredLimit);
        return current;
    }

    private void requireSameLimit(int configuredLimit) {
        if (limit != configuredLimit) {
            throw new IllegalStateException(
                    MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE + " est déjà installé pour ce processus avec une"
                            + " autre limite : une seule limite de concurrence d'indexation vaut par processus");
        }
    }

    /** Résout {@value #MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE} depuis l'environnement fourni. */
    static int configuredLimit(Map<String, String> environment) {
        String configured = Objects.requireNonNull(environment, "environment")
                .get(MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE);
        if (configured == null || configured.isBlank()) {
            return DEFAULT_MAX_CONCURRENT_INDEXING;
        }
        try {
            int parsed = Integer.parseInt(configured.trim());
            if (parsed <= 0 || parsed > MAX_CONFIGURED_CONCURRENT_INDEXING) {
                throw new IllegalArgumentException(
                        MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE + " doit être compris entre 1 et "
                                + MAX_CONFIGURED_CONCURRENT_INDEXING);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    MAX_CONCURRENT_INDEXING_ENVIRONMENT_VARIABLE + " doit être un entier", exception);
        }
    }

    static final class Permit implements AutoCloseable {
        private final Semaphore capacity;
        private boolean released;

        private Permit(Semaphore capacity) {
            this.capacity = capacity;
        }

        @Override
        public void close() {
            if (!released) {
                released = true;
                capacity.release();
            }
        }
    }
}
