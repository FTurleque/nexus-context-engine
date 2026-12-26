package com.nexus.context;

import com.nexus.search.DiacriticFolding;
import com.nexus.search.QueryStopWords;
import com.nexus.search.candidate.LineRange;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Choisit les fenêtres d'un gros fichier : autour des lignes qui contiennent le plus de termes distincts de la
 * requête, mots vides exclus, sans tenir compte de la casse ni des signes diacritiques.
 *
 * <p>Une instance sert une matérialisation : les termes de la requête n'y sont préparés qu'une fois.</p>
 */
final class QueryWindowSelector {

    /** Borne du travail par ligne, égale à celle de la requête lexicale. */
    static final int MAX_SCORED_TERMS = 128;

    private static final int QUERY_WINDOW_LINES = 5;
    private static final int MAX_QUERY_WINDOWS = 4;
    private static final int FALLBACK_HEAD_LINES = 40;
    private static final Pattern QUERY_TERM_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_$#.]+");

    private final List<String> terms;
    private final int omittedTerms;
    private boolean used;

    QueryWindowSelector(String query) {
        List<String> distinctTerms = queryTerms(query);
        terms = distinctTerms.stream().limit(MAX_SCORED_TERMS).toList();
        omittedTerms = distinctTerms.size() - terms.size();
    }

    /**
     * Refuse la suite du fichier quand le délai de matérialisation est écoulé pendant la notation. Sans ligne
     * correspondante, sert {@code semanticRange}, ou le début du fichier quand elle est nulle.
     */
    WindowSelection select(
            List<String> lines, LineRange semanticRange, Path path, ContextMaterializationBudget budget)
            throws ContextMaterializationLimitExceededException {
        used = true;
        List<ScoredLine> best = new ArrayList<>(MAX_QUERY_WINDOWS + 1);
        int matchingLines = 0;
        for (int index = 0; index < lines.size(); index++) {
            budget.checkpoint(path);
            String comparedLine = DiacriticFolding.fold(lines.get(index).toLowerCase(Locale.ROOT));
            long score = terms.stream().filter(comparedLine::contains).count();
            if (score > 0) {
                matchingLines++;
                keepBest(best, new ScoredLine(index + 1, score));
            }
        }

        if (best.isEmpty()) {
            LineRange fallback = semanticRange != null
                    ? semanticRange
                    : new LineRange(1, Math.min(lines.size(), FALLBACK_HEAD_LINES));
            return new WindowSelection(List.of(fallback), 0, 0);
        }
        List<LineRange> ranges = best.stream()
                .map(scored -> new LineRange(
                        Math.max(1, scored.line() - QUERY_WINDOW_LINES),
                        Math.min(lines.size(), scored.line() + QUERY_WINDOW_LINES)))
                .toList();
        return new WindowSelection(mergeRanges(ranges), matchingLines, best.size());
    }

    /** Un diagnostic au plus par matérialisation, sans terme de la requête, et seulement si un choix a eu lieu. */
    List<String> diagnostics() {
        if (!used || omittedTerms == 0) {
            return List.of();
        }
        return List.of("CONTEXT_QUERY_TERM_LIMIT: fenêtres choisies avec les " + MAX_SCORED_TERMS
                + " premiers termes de la requête, " + omittedTerms + " terme(s) ignoré(s)");
    }

    /**
     * Garde les {@link #MAX_QUERY_WINDOWS} meilleures lignes, par note décroissante. Les lignes arrivent dans
     * l'ordre du fichier : à note égale, la nouvelle se place après, donc la plus haute l'emporte.
     */
    private static void keepBest(List<ScoredLine> best, ScoredLine candidate) {
        int position = best.size();
        while (position > 0 && best.get(position - 1).score() < candidate.score()) {
            position--;
        }
        best.add(position, candidate);
        if (best.size() > MAX_QUERY_WINDOWS) {
            best.removeLast();
        }
    }

    /**
     * Termes distincts, dans l'ordre de la requête. La forme composée évite de couper un mot sur une marque ;
     * les mots vides sont écartés avant le pliage, pour que {@code sûr} ne devienne pas le mot vide {@code sur}.
     */
    private static List<String> queryTerms(String query) {
        String composed = Normalizer.normalize(query, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        List<String> candidates = QUERY_TERM_SEPARATOR.splitAsStream(composed)
                .filter(term -> term.length() >= 2)
                .toList();
        return QueryStopWords.retainedTerms(candidates).stream()
                .map(DiacriticFolding::fold)
                .distinct()
                .toList();
    }

    private static List<LineRange> mergeRanges(List<LineRange> ranges) {
        List<LineRange> sorted = ranges.stream()
                .sorted((left, right) -> Integer.compare(left.startLine(), right.startLine()))
                .toList();
        List<LineRange> merged = new ArrayList<>();
        for (LineRange range : sorted) {
            if (merged.isEmpty()) {
                merged.add(range);
                continue;
            }
            LineRange last = merged.getLast();
            if (range.startLine() <= last.endLine() + 1) {
                merged.set(merged.size() - 1,
                        new LineRange(last.startLine(), Math.max(last.endLine(), range.endLine())));
            } else {
                merged.add(range);
            }
        }
        return List.copyOf(merged);
    }

    /** Ligne correspondante et sa note : nombre de termes retenus distincts qu'elle contient. */
    private record ScoredLine(int line, long score) {
    }

    /** Plages à servir, nombre de lignes correspondantes et nombre de lignes qui ont ouvert une fenêtre. */
    record WindowSelection(List<LineRange> ranges, int matchingLines, int retainedLines) {
    }
}
