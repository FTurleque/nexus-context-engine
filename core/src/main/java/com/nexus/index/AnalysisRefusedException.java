package com.nexus.index;

import java.io.IOException;

/**
 * Refus d'un seul fichier par son analyseur : syntaxe, borne ou imbrication. L'indexation garde le fichier
 * sans symboles. La raison ne contient ni chemin ni contenu.
 */
public final class AnalysisRefusedException extends IOException {

    private static final long serialVersionUID = 1L;

    public AnalysisRefusedException(String reason) {
        super(reason);
    }

    public String reason() {
        return getMessage();
    }
}
