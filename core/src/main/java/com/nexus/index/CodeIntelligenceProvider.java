package com.nexus.index;

import java.io.IOException;
import java.nio.file.Path;

public interface CodeIntelligenceProvider {

    String sourceProvider();

    CodeIntelligenceSnapshot analyze(Path projectRoot) throws IOException;

    /**
     * Refuse un projet que l'opérateur n'a pas approuvé pour cette analyse. L'indexation l'appelle
     * avant de changer l'état du projet ; le provider revérifie au moment d'exécuter l'analyse.
     *
     * @throws IllegalArgumentException si le projet n'est pas approuvé, sans chemin absolu dans le message
     */
    default void requireAuthorized(Path projectRoot) {
    }
}
