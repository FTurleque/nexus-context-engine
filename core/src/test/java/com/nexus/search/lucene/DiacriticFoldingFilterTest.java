package com.nexus.search.lucene;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.OffsetAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pliage des signes diacritiques, tel que l'index lexical et la requête l'appliquent. */
class DiacriticFoldingFilterTest {

    private static final String FIELD = "content";
    /** « e » suivi de l'accent aigu combinant : même lettre que « é », autre écriture Unicode. */
    private static final String COMBINING_E_ACUTE = "e\u0301";

    @ParameterizedTest
    @CsvSource({
            "rédaction, redaction",
            "ÉTÉ, ete",
            "garçon, garcon",
            "Ångström, angstrom",
            "OrderService, orderservice",
            "V026, v026"
    })
    void foldsCaseAndDiacritics(String text, String expected) throws IOException {
        assertEquals(List.of(expected), terms(text));
    }

    @ParameterizedTest
    @CsvSource({"cœur", "æon", "straße", "smørrebrød"})
    void keepsCharactersWithoutCanonicalDecomposition(String text) throws IOException {
        assertEquals(List.of(text), terms(text));
    }

    @Test
    void precomposedAndCombiningWritingsGiveTheSameTerm() throws IOException {
        assertEquals(List.of("ete"), terms(COMBINING_E_ACUTE + "t" + COMBINING_E_ACUTE));
    }

    @Test
    void keepsCharactersOutsideTheBasicMultilingualPlane() throws IOException {
        // U+20BB7 est écrit en deux unités UTF-16 ; le « é » voisin impose le passage par le pliage.
        String ideograph = new String(Character.toChars(0x20BB7));

        assertEquals(List.of(ideograph, "ete"), terms(ideograph + " été"));
    }

    @Test
    void foldingAFoldedTermChangesNothing() throws IOException {
        for (String text : List.of("développeur", "한국어", "が")) {
            List<String> folded = terms(text);

            assertEquals(folded, terms(String.join(" ", folded)), text);
        }
    }

    @Test
    void keepsPositionsAndOffsetsOfTheSourceText() throws IOException {
        List<String> tokens = new ArrayList<>();
        try (Analyzer analyzer = new NexusTextAnalyzer();
             TokenStream stream = analyzer.tokenStream(FIELD, "la Rédaction code")) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            OffsetAttribute offset = stream.addAttribute(OffsetAttribute.class);
            PositionIncrementAttribute position = stream.addAttribute(PositionIncrementAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                tokens.add(term + ":" + offset.startOffset() + "-" + offset.endOffset()
                        + "+" + position.getPositionIncrement());
            }
            stream.end();
        }

        assertEquals(List.of("la:0-2+1", "redaction:3-12+1", "code:13-17+1"), tokens);
    }

    private static List<String> terms(String text) throws IOException {
        List<String> terms = new ArrayList<>();
        try (Analyzer analyzer = new NexusTextAnalyzer();
             TokenStream stream = analyzer.tokenStream(FIELD, text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                terms.add(term.toString());
            }
            stream.end();
        }
        return terms;
    }
}
