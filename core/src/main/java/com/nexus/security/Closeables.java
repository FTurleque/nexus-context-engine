package com.nexus.security;

import java.util.Objects;

/**
 * Fermeture de ressources lors du traitement d'un échec : un échec de fermeture ne masque jamais
 * l'exception d'origine, il lui est ajouté en {@code suppressed}.
 */
public final class Closeables {

    private Closeables() {
    }

    /**
     * Ferme chaque ressource non nulle, dans l'ordre donné, y compris après un échec de fermeture.
     * Tout échec de fermeture est ajouté en {@code suppressed} à {@code primary}, qui reste l'exception
     * propagée par l'appelant.
     *
     * @param primary exception d'origine, jamais nulle : aucun échec de fermeture n'est avalé
     * @param resources ressources à fermer ; les valeurs nulles sont ignorées
     */
    public static void closeSuppressing(Throwable primary, AutoCloseable... resources) {
        Objects.requireNonNull(primary, "primary");
        for (AutoCloseable resource : resources) {
            if (resource == null) {
                continue;
            }
            try {
                resource.close();
            } catch (Exception closeFailure) {
                if (closeFailure != primary) {
                    primary.addSuppressed(closeFailure);
                }
            }
        }
    }
}
