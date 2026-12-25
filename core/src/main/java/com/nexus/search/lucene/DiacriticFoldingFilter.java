package com.nexus.search.lucene;

import com.nexus.search.DiacriticFolding;
import org.apache.lucene.analysis.TokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

import java.io.IOException;

/**
 * Retire les signes diacritiques d'un terme selon {@link DiacriticFolding}. Un jeton fait seulement de
 * marques garde sa forme : un terme vide ne se cherche pas. Position et offsets du jeton ne changent pas.
 */
final class DiacriticFoldingFilter extends TokenFilter {

    private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

    DiacriticFoldingFilter(TokenStream input) {
        super(input);
    }

    @Override
    public boolean incrementToken() throws IOException {
        if (!input.incrementToken()) {
            return false;
        }
        // Un terme ASCII ne se plie pas : aucune allocation.
        if (!DiacriticFolding.isAscii(term)) {
            String folded = DiacriticFolding.fold(term);
            term.setEmpty().append(folded);
        }
        return true;
    }
}
