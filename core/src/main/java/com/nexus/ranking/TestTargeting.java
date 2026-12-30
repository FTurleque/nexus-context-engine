package com.nexus.ranking;

import com.nexus.search.candidate.SearchCandidate;

import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reconnaît une requête qui vise un fichier de test (BE-0101) : la requête entière est le nom du fichier,
 * avec ou sans extension, ou le nom du symbole trouvé ; ou l'un de ses mots est le nom du fichier, quand
 * ce nom désigne lui-même un test.
 */
final class TestTargeting {

    private static final Pattern TERM_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_$#.\\-]+");

    private TestTargeting() {
    }

    static boolean matches(String query, SearchCandidate candidate) {
        Path name = candidate.path().getFileName();
        if (name == null) {
            return false;
        }
        String fileName = name.toString();
        int extension = fileName.lastIndexOf('.');
        String stem = extension > 0 ? fileName.substring(0, extension) : fileName;

        String whole = query.trim();
        if (whole.equalsIgnoreCase(fileName) || whole.equalsIgnoreCase(stem) || namesSymbol(whole, candidate)) {
            return true;
        }
        boolean distinctive = namesATest(stem);
        return TERM_SEPARATOR.splitAsStream(whole)
                .map(TestTargeting::withoutTrailingDots)
                .anyMatch(term -> term.equalsIgnoreCase(fileName) || distinctive && term.equalsIgnoreCase(stem));
    }

    private static boolean namesSymbol(String query, SearchCandidate candidate) {
        return candidate.symbol() != null
                && (query.equalsIgnoreCase(candidate.symbol().name())
                        || query.equalsIgnoreCase(candidate.symbol().qualifiedName()));
    }

    /** « search » est un mot ordinaire ; « SearchServiceTest » ou « test_parser » désignent un test. */
    private static boolean namesATest(String stem) {
        String lower = stem.toLowerCase(Locale.ROOT);
        return stem.endsWith("IT")
                || !lower.equals("test") && !lower.equals("tests") && !lower.equals("spec")
                        && (lower.contains("test") || lower.endsWith(".spec"));
    }

    private static String withoutTrailingDots(String term) {
        int end = term.length();
        while (end > 0 && term.charAt(end - 1) == '.') {
            end--;
        }
        return term.substring(0, end);
    }
}
