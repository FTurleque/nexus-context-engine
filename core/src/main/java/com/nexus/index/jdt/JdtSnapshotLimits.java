package com.nexus.index.jdt;

import java.io.IOException;

/** Plafonds de symboles et de relations retenus par une analyse JDT LS. */
record JdtSnapshotLimits(int maxSymbols, int maxRelations) {

    static final int MAX_SNAPSHOT_SYMBOLS = 100_000;
    static final int MAX_SNAPSHOT_RELATIONS = 500_000;

    JdtSnapshotLimits {
        if (maxSymbols <= 0 || maxSymbols > MAX_SNAPSHOT_SYMBOLS) {
            throw new IllegalArgumentException("maxSymbols snapshot doit être compris entre 1 et " + MAX_SNAPSHOT_SYMBOLS);
        }
        if (maxRelations <= 0 || maxRelations > MAX_SNAPSHOT_RELATIONS) {
            throw new IllegalArgumentException("maxRelations snapshot doit être compris entre 1 et " + MAX_SNAPSHOT_RELATIONS);
        }
    }

    static JdtSnapshotLimits defaults() {
        return new JdtSnapshotLimits(MAX_SNAPSHOT_SYMBOLS, MAX_SNAPSHOT_RELATIONS);
    }

    static IOException exceeded(int maximum, String kind) {
        return new IOException("JDT LS dépasse la limite de snapshot de " + maximum + " " + kind);
    }
}
