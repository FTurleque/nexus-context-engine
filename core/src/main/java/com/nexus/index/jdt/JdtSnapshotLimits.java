package com.nexus.index.jdt;

import com.nexus.index.CodeIntelligenceMetadataPolicy;

import java.io.IOException;

/** Plafonds de symboles et de relations retenus par une analyse JDT LS, dans la limite commune des snapshots. */
record JdtSnapshotLimits(int maxSymbols, int maxRelations) {

    static final int MAX_SNAPSHOT_SYMBOLS = CodeIntelligenceMetadataPolicy.MAX_SNAPSHOT_SYMBOLS;
    static final int MAX_SNAPSHOT_RELATIONS = CodeIntelligenceMetadataPolicy.MAX_SNAPSHOT_RELATIONS;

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
