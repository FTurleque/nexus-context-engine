package com.nexus.persistence.sqlite;

import org.sqlite.ProgressHandler;

import java.sql.Connection;
import java.sql.SQLException;

/** Travail de SQLite en pas de sa machine virtuelle : un compte qui ne dépend pas du poste. */
final class SqliteVirtualMachineSteps {

    private static final int STEPS_PER_CALL = 10;

    private SqliteVirtualMachineSteps() {
    }

    /** Pas faits par {@code work} sur {@code connection}, à {@value #STEPS_PER_CALL} près. */
    static long count(Connection connection, Work work) throws SQLException {
        long[] calls = new long[1];
        ProgressHandler.setHandler(connection, STEPS_PER_CALL, new ProgressHandler() {
            @Override
            protected int progress() {
                calls[0]++;
                return 0;
            }
        });
        try {
            work.run();
        } finally {
            ProgressHandler.clearHandler(connection);
        }
        return calls[0] * STEPS_PER_CALL;
    }

    @FunctionalInterface
    interface Work {
        void run() throws SQLException;
    }
}
