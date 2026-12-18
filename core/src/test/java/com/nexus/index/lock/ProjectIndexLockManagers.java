package com.nexus.index.lock;

/**
 * Fabrique de test : gestionnaire de verrou limité au processus, pour les tests unitaires qui n'ont
 * pas de {@code NEXUS_HOME}. La production n'expose que {@link ProjectIndexLockManager#fileBacked}.
 */
public final class ProjectIndexLockManagers {

    private ProjectIndexLockManagers() {
    }

    /** Verrouillage limité au processus, avec le budget d'indexations concurrentes par défaut. */
    public static ProjectIndexLockManager processLocalOnly() {
        return new ProjectIndexLockManager(null, IndexingCapacityGate.DEFAULT_MAX_CONCURRENT_INDEXING);
    }

    /**
     * Remet à zéro le budget d'indexations concurrentes du processus, pour les tests qui composent
     * plusieurs limites. Aucun code de production ne dispose de cette remise à zéro.
     */
    public static void resetCapacity() {
        IndexingCapacityGate.resetForTests();
    }
}
