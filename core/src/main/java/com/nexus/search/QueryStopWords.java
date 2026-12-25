package com.nexus.search;

import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Liste fermée des mots vides français et anglais d'une requête.
 *
 * <p>Un mot réservé de langage n'y entre pas : il peut être le terme recherché. La seule exception est
 * {@code of}, mot réservé de la norme SQL, que la capacité OpenSpec {@code context-file-fragments} nomme
 * comme mot vide. Un mot accentué est reconnu avec et sans ses signes diacritiques.</p>
 */
public final class QueryStopWords {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    private static final String FRENCH = """
            le la les l un une des du de d au aux et ou ni mais donc que qui quoi dont
            ce cet cette ces se sa ses leur leurs notre nos votre vos
            il elle ils elles nous vous je tu est sont être ont avoir
            pour par avec sans sous sur dans en vers chez entre comme si ne pas
            quand comment quel quelle quels quelles
            """;

    private static final String ENGLISH = """
            the a an of was were be been being have had that these those
            it its their our your which what how who does did
            """;

    /** Mots de la liste, en minuscules. */
    static final Set<String> WORDS = Stream.of(FRENCH, ENGLISH)
            .flatMap(words -> words.lines().flatMap(line -> Stream.of(line.split(" "))))
            .flatMap(word -> Stream.of(word, withoutDiacritics(word)))
            .collect(Collectors.toUnmodifiableSet());

    private QueryStopWords() {
    }

    /**
     * Termes distincts, dans leur ordre d'arrivée, sans les mots vides ; quand tous sont des mots vides,
     * ils sont tous rendus.
     */
    public static List<String> retainedTerms(Collection<String> terms) {
        Set<String> distinct = new LinkedHashSet<>(terms);
        List<String> retained = distinct.stream()
                .filter(term -> !WORDS.contains(term.toLowerCase(Locale.ROOT)))
                .toList();
        return retained.isEmpty() ? List.copyOf(distinct) : retained;
    }

    private static String withoutDiacritics(String word) {
        return DIACRITICS.matcher(Normalizer.normalize(word, Normalizer.Form.NFD)).replaceAll("");
    }
}
