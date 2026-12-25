package com.nexus.index;

/** Raised when the process-wide indexing concurrency budget is exhausted. */
public final class IndexingCapacityExceededException extends IllegalStateException {

    /** Message public commun aux adaptateurs REST et MCP. */
    public static final String PUBLIC_MESSAGE = "Capacité d'indexation temporairement saturée";

    private final int limit;

    public IndexingCapacityExceededException(int limit) {
        this("Capacité globale d'indexation saturée (maximum " + limit + " indexation(s) simultanée(s))", limit);
    }

    private IndexingCapacityExceededException(String message, int limit) {
        super(message);
        this.limit = limit;
    }

    /** Saturation des vérifications de fraîcheur : même type, donc même réponse publique sur chaque canal. */
    public static IndexingCapacityExceededException forFreshnessChecks(int limit) {
        return new IndexingCapacityExceededException("Capacité de vérification de fraîcheur saturée (maximum "
                + limit + " vérification(s) simultanée(s), une seule par projet)", limit);
    }

    public int limit() {
        return limit;
    }
}
