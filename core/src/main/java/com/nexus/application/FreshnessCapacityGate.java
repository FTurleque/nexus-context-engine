package com.nexus.application;

import com.nexus.index.IndexingCapacityExceededException;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Borne non bloquante des vérifications de fraîcheur d'une application : chacune relit et hache les
 * fichiers du projet. Elle est distincte des places d'indexation, qu'elle ne consomme pas.
 */
final class FreshnessCapacityGate {

    /** Même valeur que le nombre d'indexations simultanées par défaut. */
    static final int MAX_CONCURRENT_CHECKS = 2;

    private final Set<UUID> running = new HashSet<>();

    /**
     * Réserve une place pour {@code projectId}, sans attente.
     *
     * @throws IndexingCapacityExceededException si toutes les places sont prises ou si le projet est
     *         déjà en cours de vérification
     */
    synchronized Permit acquire(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        if (running.size() >= MAX_CONCURRENT_CHECKS || running.contains(projectId)) {
            throw IndexingCapacityExceededException.forFreshnessChecks(MAX_CONCURRENT_CHECKS);
        }
        running.add(projectId);
        return () -> release(projectId);
    }

    private synchronized void release(UUID projectId) {
        running.remove(projectId);
    }

    @FunctionalInterface
    interface Permit extends AutoCloseable {
        @Override
        void close();
    }
}
