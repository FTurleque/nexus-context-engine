package com.nexus.search;

import java.text.Normalizer;

/**
 * Règle de pliage des signes diacritiques, commune à l'index lexical et au choix des fenêtres de contexte :
 * décomposition canonique (NFD), puis suppression des marques Unicode (catégorie M). Un caractère sans
 * décomposition ({@code œ}, {@code æ}, {@code ß}, {@code ø}) reste tel quel.
 */
public final class DiacriticFolding {

    private static final int FIRST_NON_ASCII = 0x80;

    private DiacriticFolding() {
    }

    /** Texte sans signe diacritique ; un texte fait seulement de marques garde sa forme. */
    public static String fold(CharSequence text) {
        if (isAscii(text)) {
            return text.toString();
        }
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder folded = new StringBuilder(decomposed.length());
        decomposed.codePoints()
                .filter(codePoint -> !isMark(codePoint))
                .forEach(folded::appendCodePoint);
        return folded.isEmpty() ? text.toString() : folded.toString();
    }

    /** Cas majoritaire du code source : rien à plier. */
    public static boolean isAscii(CharSequence text) {
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) >= FIRST_NON_ASCII) {
                return false;
            }
        }
        return true;
    }

    private static boolean isMark(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true;
            default -> false;
        };
    }
}
