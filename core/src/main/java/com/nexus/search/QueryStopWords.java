package com.nexus.search;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Liste fermée des mots vides français et anglais d'une requête.
 *
 * <p>Un mot réservé de langage n'y entre pas : il peut être le terme recherché.
 * Un mot accentué est reconnu avec et sans ses signes diacritiques.</p>
 */
public final class QueryStopWords {

    private static final String FRENCH = """
            le la les l un une des du de d au aux et ou ni mais donc que qui quoi dont
            ce cet cette ces se sa ses leur leurs notre nos votre vos
            il elle ils elles nous vous je tu est sont être ont avoir
            pour par avec sans sous sur dans en vers chez entre comme si ne pas
            quand quel quelle quels quelles
            """;

    private static final String ENGLISH = """
            the a an was were be been being have had that these those
            it its their our your which what how who does did
            """;

    /** Mot vide dans une requête en français seulement. */
    private static final String COMMENT = "comment";

    private static final int MIN_TERM_LENGTH = 2;

    private static final Set<String> FRENCH_WORDS = words(FRENCH);

    /** Mots toujours vides, en minuscules ; {@value #COMMENT} n'en est pas. */
    static final Set<String> WORDS = Stream.of(FRENCH_WORDS, words(ENGLISH))
            .flatMap(Set::stream)
            .collect(Collectors.toUnmodifiableSet());

    private QueryStopWords() {
    }

    /**
     * Termes distincts d'au moins {@value #MIN_TERM_LENGTH} caractères, dans leur ordre d'arrivée, sans les mots
     * vides ; quand tous sont des mots vides, ils sont tous rendus. Une requête est en français si un autre terme
     * que {@value #COMMENT} est un mot vide français, élision comprise ({@code l}, {@code d}).
     */
    public static List<String> retainedTerms(Collection<String> terms) {
        Set<String> distinct = terms.stream()
                .filter(term -> term.length() >= MIN_TERM_LENGTH)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        boolean french = terms.stream().anyMatch(term -> FRENCH_WORDS.contains(term.toLowerCase(Locale.ROOT)));
        List<String> retained = distinct.stream()
                .filter(term -> !isStopWord(term.toLowerCase(Locale.ROOT), french))
                .toList();
        return retained.isEmpty() ? List.copyOf(distinct) : retained;
    }

    private static boolean isStopWord(String word, boolean french) {
        return WORDS.contains(word) || (french && word.equals(COMMENT));
    }

    private static Set<String> words(String list) {
        return list.lines()
                .flatMap(line -> Stream.of(line.split(" ")))
                .flatMap(word -> Stream.of(word, DiacriticFolding.fold(word)))
                .collect(Collectors.toUnmodifiableSet());
    }
}
