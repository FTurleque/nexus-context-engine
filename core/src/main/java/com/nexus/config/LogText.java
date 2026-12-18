package com.nexus.config;

import java.util.Objects;

/**
 * Assainissement du texte écrit dans les journaux : pas de forge de ligne, taille bornée.
 *
 * <p>Un message d'exception peut reprendre une valeur fournie par un client (par exemple un chemin de
 * racine de projet). Écrit tel quel, un saut de ligne y forgerait une fausse ligne de journal et un
 * message de plusieurs mégaoctets gonflerait le journal. {@link #sanitize(String, int)} remplace les
 * caractères de contrôle, les séparateurs de ligne Unicode et les contrôles bidirectionnels, et borne
 * la longueur ; {@link #sanitized(Throwable)} applique la même règle à toute une chaîne de causes, en
 * conservant les piles. Le contenu des messages n'est pas expurgé pour autant : les chemins locaux
 * restent lisibles par l'opérateur.</p>
 */
public final class LogText {

    /** Longueur maximale, en points de code, d'un message d'exception journalisé. */
    public static final int MAX_MESSAGE_CODE_POINTS = 512;

    /** Nombre maximal de causes parcourues, la première exception comprise. */
    public static final int MAX_CAUSE_DEPTH = 8;

    /** Marque ajoutée à un texte tronqué. */
    public static final String TRUNCATION_MARKER = "…[tronqué]";

    private LogText() {
    }

    /**
     * Rend {@code value} sans caractère de contrôle ni séparateur de ligne, borné à {@code maxCodePoints}.
     *
     * @return le texte assaini ; {@code "null"} pour une valeur absente
     */
    public static String sanitize(String value, int maxCodePoints) {
        if (maxCodePoints < 1) {
            throw new IllegalArgumentException("maxCodePoints doit être positif");
        }
        if (value == null) {
            return "null";
        }
        StringBuilder result = new StringBuilder(Math.min(value.length(), maxCodePoints + TRUNCATION_MARKER.length()));
        int kept = 0;
        int index = 0;
        while (index < value.length()) {
            int codePoint = value.codePointAt(index);
            if (kept == maxCodePoints) {
                result.append(TRUNCATION_MARKER);
                break;
            }
            result.appendCodePoint(isUnsafe(codePoint) ? '?' : codePoint);
            kept++;
            index += Character.charCount(codePoint);
        }
        return result.toString();
    }

    /** Copie de {@code failure} dont les messages sont assainis, même pile, causes bornées. */
    public static Throwable sanitized(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        return sanitized(failure, 1);
    }

    private static Throwable sanitized(Throwable failure, int depth) {
        Throwable cause = failure.getCause();
        Throwable sanitizedCause = cause != null && cause != failure && depth < MAX_CAUSE_DEPTH
                ? sanitized(cause, depth + 1)
                : null;
        SanitizedFailure copy = new SanitizedFailure(
                sanitize(failure.getClass().getName() + ": " + failure.getMessage(), MAX_MESSAGE_CODE_POINTS),
                sanitizedCause);
        copy.setStackTrace(failure.getStackTrace());
        return copy;
    }

    /** Vrai pour un contrôle, un séparateur de ligne ou de paragraphe, ou un contrôle bidirectionnel. */
    static boolean isUnsafe(int codePoint) {
        return Character.isISOControl(codePoint)
                || codePoint == 0x2028 || codePoint == 0x2029
                || codePoint == 0x061C || codePoint == 0x200E || codePoint == 0x200F
                || (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069);
    }

    /** Exception de journal : {@code toString} rend le message assaini, qui porte déjà le nom de la classe d'origine. */
    private static final class SanitizedFailure extends Throwable {

        private static final long serialVersionUID = 1L;

        SanitizedFailure(String message, Throwable cause) {
            super(message, cause, false, true);
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }
}
