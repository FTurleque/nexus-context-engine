package com.nexus.index;

/** Raised when the process-wide indexing concurrency budget is exhausted. */
public final class IndexingCapacityExceededException extends IllegalStateException {

    /** Message public commun aux adaptateurs REST et MCP. */
    public static final String PUBLIC_MESSAGE = "Capacité d'indexation temporairement saturée";

    private final int limit;

    public IndexingCapacityExceededException(int limit) {
        super("Capacité globale d'indexation saturée (maximum " + limit + " indexation(s) simultanée(s))");
        this.limit = limit;
    }

    public int limit() {
        return limit;
    }
}
