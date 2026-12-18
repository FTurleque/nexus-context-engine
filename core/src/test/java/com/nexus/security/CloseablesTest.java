package com.nexus.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CloseablesTest {

    @Test
    void closesEveryResourceInOrderAndIgnoresNulls() {
        List<String> closed = new ArrayList<>();
        Closeables.closeSuppressing(new IOException("primary"), () -> closed.add("first"), null,
                () -> closed.add("second"));

        assertEquals(List.of("first", "second"), closed);
    }

    @Test
    void addsEveryCloseFailureAsSuppressedAndStillClosesTheNextResource() {
        IOException primary = new IOException("primary");
        IOException firstFailure = new IOException("first");
        IllegalStateException secondFailure = new IllegalStateException("second");
        List<String> closed = new ArrayList<>();

        Closeables.closeSuppressing(primary,
                () -> {
                    throw firstFailure;
                },
                () -> closed.add("after-failure"),
                () -> {
                    throw secondFailure;
                });

        assertEquals(List.of("after-failure"), closed);
        assertArrayEquals(new Throwable[] {firstFailure, secondFailure}, primary.getSuppressed());
    }

    @Test
    void doesNotSuppressThePrimaryIntoItself() {
        IOException primary = new IOException("primary");

        Closeables.closeSuppressing(primary, () -> {
            throw primary;
        });

        assertEquals(0, primary.getSuppressed().length);
    }

    @Test
    void refusesANullPrimaryRatherThanSwallowingAFailure() {
        assertThrows(NullPointerException.class, () -> Closeables.closeSuppressing(null, () -> { }));
    }
}
