package com.nexus.config;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Configuration de sécurité partagée par les primitives et les adaptateurs.
 *
 * <p>Les deux postures de sécurité ({@value #STRICT_PATH_IO_ENV} et
 * {@value NexusPaths#REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE}) valent pour tout le
 * processus : {@code SafeFileIO} et le stockage privé les consultent à chaque ouverture. La
 * composition root les installe par {@link #configure(Map)} depuis l'environnement qu'elle a
 * résolu ; ce paquet ne lit jamais l'environnement du processus lui-même. La propriété JVM
 * correspondante reste prioritaire.</p>
 *
 * <p>Ordre d'initialisation : aucune primitive {@code SafeFileIO} ni {@code PrivateStoragePolicy}
 * ne doit être appelée avant la composition root ({@code NexusApplicationFactory}, ou
 * {@code NexusRestExposureGuard} pour l'adaptateur REST). Tant que {@link #configure(Map)} n'a
 * pas été appelée, seules les propriétés JVM s'appliquent et les postures fixées par
 * l'environnement sont ignorées.</p>
 *
 * <p>Une seule posture vaut par processus : une fois installée, une posture différente (après
 * normalisation : espaces retirés, casse ignorée ; valeur absente, blanche et {@code false}
 * équivalentes, car elles donnent la même posture) est
 * refusée par {@link IllegalStateException}, les mêmes postures sont acceptées sans effet. Seuls les
 * tests remettent l'état à zéro, par {@link #resetForTests()}.</p>
 */
public final class SecurityPolicy {
    public static final String STRICT_PATH_IO_PROPERTY = "nexus.requireStrictPathIo";
    public static final String STRICT_PATH_IO_ENV = "NEXUS_REQUIRE_STRICT_PATH_IO";

    private static final Object INSTALLATION = new Object();
    private static volatile Posture posture = Posture.UNSET;
    private static boolean installed;

    private SecurityPolicy() { }

    /**
     * Installe les postures de sécurité résolues par la composition root. Seules les deux
     * variables de posture sont retenues ; leur validation est faite à la lecture.
     *
     * @throws IllegalStateException si une posture différente est déjà installée pour le processus ;
     *         les postures installées restent en vigueur
     */
    public static void configure(Map<String, String> environment) {
        Posture requested = requested(environment);
        synchronized (INSTALLATION) {
            requireCompatible(requested);
            posture = requested;
            installed = true;
        }
    }

    /**
     * Vérifie, sans rien installer, que {@link #configure(Map)} accepterait ces postures : la
     * composition root valide ainsi toutes ses politiques avant d'en installer aucune.
     *
     * @throws IllegalStateException si une posture différente est déjà installée
     */
    public static void requireCompatible(Map<String, String> environment) {
        requireCompatible(requested(environment));
    }

    private static Posture requested(Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        return new Posture(
                normalized(environment.get(STRICT_PATH_IO_ENV)),
                normalized(environment.get(NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE)));
    }

    private static void requireCompatible(Posture requested) {
        synchronized (INSTALLATION) {
            if (installed) {
                rejectDifference(STRICT_PATH_IO_ENV, posture.strictPathIo(), requested.strictPathIo());
                rejectDifference(NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE,
                        posture.requirePrivateStorage(), requested.requirePrivateStorage());
            }
        }
    }

    /** Remet l'état de processus à zéro. Réservé aux tests : aucun code de production ne l'appelle. */
    public static void resetForTests() {
        synchronized (INSTALLATION) {
            posture = Posture.UNSET;
            installed = false;
        }
    }

    /** Forme canonique d'une posture : « absent », blanc et {@code false} donnent la même (nulle). */
    private static String normalized(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toLowerCase(Locale.ROOT);
        return "false".equals(canonical) ? null : canonical;
    }

    private static void rejectDifference(String variable, String installedValue, String requestedValue) {
        if (!Objects.equals(installedValue, requestedValue)) {
            throw new IllegalStateException(variable + " est déjà installé pour ce processus avec une autre valeur"
                    + " : une seule posture de sécurité vaut par processus");
        }
    }

    public static boolean requireStrictPathIo() {
        return booleanSetting(STRICT_PATH_IO_PROPERTY, STRICT_PATH_IO_ENV, posture.strictPathIo());
    }

    public static boolean requirePrivateStorage() {
        return booleanSetting(
                NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY,
                NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE,
                posture.requirePrivateStorage());
    }

    static boolean booleanSetting(String property, String environment, String configuredValue) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            value = configuredValue;
        }
        if (value == null || value.isBlank() || "false".equalsIgnoreCase(value.trim())) {
            return false;
        }
        if ("true".equalsIgnoreCase(value.trim())) {
            return true;
        }
        throw new IllegalStateException(environment + " doit valoir true ou false");
    }

    public static void requireHardenedStorageAndTraversal() {
        if (!requirePrivateStorage()) {
            throw new IllegalStateException("Une exposition hardened exige "
                    + NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE + "=true");
        }
        if (!requireStrictPathIo()) {
            throw new IllegalStateException("Une exposition hardened exige " + STRICT_PATH_IO_ENV + "=true");
        }
    }

    private record Posture(String strictPathIo, String requirePrivateStorage) {
        private static final Posture UNSET = new Posture(null, null);
    }
}
