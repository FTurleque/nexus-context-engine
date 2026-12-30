package com.nexus.index.scan;

import java.io.IOException;

/** Borne du scan dépassée : un échec du projet entier, jamais celui de l'entrée en cours de lecture. */
final class ScanBudgetExceededException extends IOException {

    private static final long serialVersionUID = 1L;

    ScanBudgetExceededException(String excess) {
        super("Corpus d'indexation trop volumineux : " + excess);
    }
}
