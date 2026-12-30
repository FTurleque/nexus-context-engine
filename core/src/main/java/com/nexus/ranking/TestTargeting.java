package com.nexus.ranking;

import com.nexus.search.candidate.SearchCandidate;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reconnaît, pour une requête, les fichiers de test qu'elle vise (BE-0101) : la requête entière est le nom
 * du fichier, avec ou sans extension, ou le nom du symbole trouvé ; un de ses mots désigne ce symbole avec
 * son type ({@code Classe#methode}, {@code Classe.methode}), ou nomme le fichier, seul ou qualifié, quand
 * ce nom désigne lui-même un test. La requête est découpée une seule fois, à la construction.
 */
final class TestTargeting {

    private static final Pattern TERM_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_$#.\\-]+");
    private static final Pattern MEMBER_SEPARATOR = Pattern.compile("[#.]");

    private final String whole;
    /** Mots de la requête, en minuscules et sans point final. */
    private final Set<String> terms = new LinkedHashSet<>();
    /** Mots qui portent un {@code .} ou un {@code #}, et leurs segments. */
    private final List<String> references;
    private final Set<String> segments = new LinkedHashSet<>();

    TestTargeting(String query) {
        whole = query.trim();
        TERM_SEPARATOR.splitAsStream(whole)
                .map(term -> withoutTrailingDots(term).toLowerCase(Locale.ROOT))
                .filter(term -> !term.isEmpty())
                .forEach(terms::add);
        references = terms.stream()
                .filter(term -> MEMBER_SEPARATOR.matcher(term).find())
                .toList();
        references.forEach(term -> MEMBER_SEPARATOR.splitAsStream(term).forEach(segments::add));
    }

    boolean matches(SearchCandidate candidate) {
        Path name = candidate.path().getFileName();
        if (name == null) {
            return false;
        }
        String fileName = name.toString();
        int extension = fileName.lastIndexOf('.');
        String stem = extension > 0 ? fileName.substring(0, extension) : fileName;

        if (whole.equalsIgnoreCase(fileName)
                || whole.equalsIgnoreCase(stem)
                || candidate.hasSymbolNamed(whole)
                || references.stream().anyMatch(candidate::hasSymbolNamed)
                || terms.contains(fileName.toLowerCase(Locale.ROOT))) {
            return true;
        }
        String lowerStem = stem.toLowerCase(Locale.ROOT);
        return namesATest(stem) && (terms.contains(lowerStem) || segments.contains(lowerStem));
    }

    /**
     * Formes de nom de test des langages reconnus par le scan : « SearchServiceTest », « StoreIT »,
     * « test_parser », « parser_test », « order.spec ». « search », « latest » ou « contest » sont des mots.
     */
    private static boolean namesATest(String stem) {
        String lower = stem.toLowerCase(Locale.ROOT);
        return suffixed(stem, "Test") || suffixed(stem, "Tests") || suffixed(stem, "IT")
                || lower.startsWith("test_") || lower.endsWith("_test")
                || lower.endsWith(".test") || lower.endsWith(".spec");
    }

    private static boolean suffixed(String stem, String suffix) {
        return stem.length() > suffix.length() && stem.endsWith(suffix);
    }

    private static String withoutTrailingDots(String term) {
        int end = term.length();
        while (end > 0 && term.charAt(end - 1) == '.') {
            end--;
        }
        return term.substring(0, end);
    }
}
