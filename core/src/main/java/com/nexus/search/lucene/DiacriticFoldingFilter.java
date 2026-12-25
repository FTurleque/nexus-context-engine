package com.nexus.search.lucene;

import org.apache.lucene.analysis.TokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

import java.io.IOException;
import java.text.Normalizer;

/**
 * Retire les signes diacritiques d'un terme : décomposition canonique (NFD), puis suppression des
 * marques Unicode (catégorie M). Un caractère sans décomposition ({@code œ}, {@code æ}, {@code ß},
 * {@code ø}) reste tel quel. Position et offsets du jeton ne changent pas.
 */
final class DiacriticFoldingFilter extends TokenFilter {

    private static final int FIRST_NON_ASCII = 0x80;

    private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

    DiacriticFoldingFilter(TokenStream input) {
        super(input);
    }

    @Override
    public boolean incrementToken() throws IOException {
        if (!input.incrementToken()) {
            return false;
        }
        if (!isAscii()) {
            fold();
        }
        return true;
    }

    /** Cas majoritaire du code source : rien à plier, aucune allocation. */
    private boolean isAscii() {
        char[] buffer = term.buffer();
        for (int index = 0; index < term.length(); index++) {
            if (buffer[index] >= FIRST_NON_ASCII) {
                return false;
            }
        }
        return true;
    }

    private void fold() {
        String decomposed = Normalizer.normalize(term, Normalizer.Form.NFD);
        StringBuilder folded = new StringBuilder(decomposed.length());
        decomposed.codePoints()
                .filter(codePoint -> !isMark(codePoint))
                .forEach(folded::appendCodePoint);
        // Un jeton fait seulement de marques garde sa forme : un terme vide ne se cherche pas.
        if (!folded.isEmpty()) {
            term.setEmpty().append(folded);
        }
    }

    private static boolean isMark(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true;
            default -> false;
        };
    }
}
