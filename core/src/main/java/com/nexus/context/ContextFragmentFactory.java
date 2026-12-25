package com.nexus.context;

import com.nexus.context.model.ContextFragment;
import com.nexus.index.CodeSymbol;
import com.nexus.project.ProjectDescriptor;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.QueryStopWords;
import com.nexus.security.OversizedSecretException;
import com.nexus.security.ProjectPathGuard;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.SafeFileIO;
import com.nexus.security.SensitiveContentRedactor;
import com.nexus.token.TokenEstimator;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Transforme les candidats classés en fragments de source concrets.
 *
 * <p>Cette classe constitue la frontière de matérialisation des
 * {@code SearchCandidate}. Aucun chemin fourni par une stratégie ou un enricher
 * n'est lu directement : il est d'abord résolu et validé par
 * {@link ProjectPathGuard}, puis ouvert par {@link SafeFileIO} qui refuse de
 * suivre un lien symbolique sur le composant final au moment de l'ouverture.
 * Les sources synthétiques Git/instructions/skills sont construites par leurs
 * factories dédiées à partir de contenu déjà chargé et ne passent pas par cette
 * lecture de fichiers candidats.</p>
 *
 * <p>Les symboles utilisent leurs bornes AST. Les candidats fichier servent de
 * repli : le fichier complet est conservé lorsqu'il est court, sinon des
 * fenêtres lexicales sont extraites autour des lignes qui contiennent le plus de
 * termes distincts de la requête, mots vides exclus. Les secrets
 * à forte confiance sont expurgés avant la construction des fragments retournés.</p>
 */
public final class ContextFragmentFactory {

    private static final System.Logger LOGGER = System.getLogger(ContextFragmentFactory.class.getName());
    private static final int SYMBOL_CONTEXT_LINES = 2;
    private static final int QUERY_WINDOW_LINES = 5;
    private static final int MAX_QUERY_WINDOWS = 4;
    private static final int FALLBACK_HEAD_LINES = 40;
    private static final Pattern QUERY_TERM_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_$#.]+");
    static final int MAX_MATERIALIZED_SOURCE_LINES = 100_000;

    private final TokenEstimator tokenEstimator;
    private final ContextMaterializationLimits materializationLimits;

    public ContextFragmentFactory(TokenEstimator tokenEstimator) {
        this(tokenEstimator, ContextMaterializationLimits.defaults());
    }

    /** Variante de composition : bornes de matérialisation résolues par la composition root. */
    public ContextFragmentFactory(TokenEstimator tokenEstimator, ContextMaterializationLimits materializationLimits) {
        this.tokenEstimator = Objects.requireNonNull(tokenEstimator, "tokenEstimator");
        this.materializationLimits = Objects.requireNonNull(materializationLimits, "materializationLimits");
    }

    public List<ContextFragment> create(
            ProjectDescriptor project,
            String query,
            List<RankedCandidate> rankedCandidates,
            int tokenBudget) throws IOException {
        return create(
                project,
                query,
                rankedCandidates,
                tokenBudget,
                materializationLimits.newBudget());
    }

    public List<ContextFragment> create(
            ProjectDescriptor project,
            String query,
            List<RankedCandidate> rankedCandidates,
            int tokenBudget,
            ContextMaterializationBudget materializationBudget) throws IOException {
        return materialize(
                project,
                query,
                rankedCandidates,
                tokenBudget,
                materializationBudget).fragments();
    }

    MaterializationResult materialize(
            ProjectDescriptor project,
            String query,
            List<RankedCandidate> rankedCandidates,
            int tokenBudget) throws IOException {
        return materialize(
                project,
                query,
                rankedCandidates,
                tokenBudget,
                materializationLimits.newBudget());
    }

    MaterializationResult materialize(
            ProjectDescriptor project,
            String query,
            List<RankedCandidate> rankedCandidates,
            int tokenBudget,
            ContextMaterializationBudget materializationBudget) throws IOException {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(rankedCandidates, "rankedCandidates");
        Objects.requireNonNull(materializationBudget, "materializationBudget");
        if (tokenBudget <= 0) {
            throw new IllegalArgumentException("tokenBudget must be greater than zero");
        }

        ProjectPathGuard pathGuard = new ProjectPathGuard(project.rootPath());
        Map<Path, List<RankedCandidate>> byPath = new LinkedHashMap<>();
        for (RankedCandidate candidate : rankedCandidates) {
            byPath.computeIfAbsent(candidate.candidate().path(), ignored -> new ArrayList<>())
                    .add(candidate);
        }

        List<ContextFragment> fragments = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        for (Map.Entry<Path, List<RankedCandidate>> entry : byPath.entrySet()) {
            Path candidatePath = entry.getKey();
            try {
                Path absolutePath = requireReadableCandidate(pathGuard, candidatePath);
                Path relativePath = pathGuard.root().relativize(absolutePath);
                String content = SensitiveContentRedactor.redact(materializationBudget.readUtf8NoFollow(absolutePath));
                List<String> lines = materializeLines(content, relativePath);
                int sourceLineCount = lines.size();
                List<RankedCandidate> symbolCandidates = entry.getValue().stream()
                        .filter(candidate -> candidate.candidate().symbol() != null)
                        .toList();

                if (!symbolCandidates.isEmpty()) {
                    for (RankedCandidate candidate : symbolCandidates) {
                        ContextFragment fragment = symbolFragment(relativePath, lines, sourceLineCount, candidate);
                        if (fragment != null) {
                            fragments.add(fragment);
                        }
                    }
                    continue;
                }

                RankedCandidate fileCandidate = entry.getValue().getFirst();
                fragments.addAll(fileFragments(relativePath, lines, query, fileCandidate, tokenBudget));
            } catch (OversizedSecretException exception) {
                String diagnostic = new PublicDiagnosticPolicy(List.of(project.rootPath())).render(
                        new PublicDiagnosticPolicy.Diagnostic(
                                "CONTEXT_REDACTION_LIMIT",
                                "Candidat de contexte exclu : " + OversizedSecretException.PUBLIC_REASON,
                                candidatePath, exception.getClass().getSimpleName()), project.rootPath());
                diagnostics.add(diagnostic);
                LOGGER.log(System.Logger.Level.WARNING, diagnostic);
            } catch (ContextMaterializationLimitExceededException exception) {
                String diagnostic = materializationDiagnostic(project.rootPath(), candidatePath, exception);
                diagnostics.add(diagnostic);
                LOGGER.log(System.Logger.Level.WARNING, diagnostic);
                break;
            } catch (IOException exception) {
                String diagnostic = materializationDiagnostic(project.rootPath(), candidatePath, exception);
                diagnostics.add(diagnostic);
                LOGGER.log(System.Logger.Level.WARNING, diagnostic);
            }
        }
        return new MaterializationResult(fragments, diagnostics);
    }

    private static Path requireReadableCandidate(ProjectPathGuard pathGuard, Path candidatePath) throws IOException {
        Path contained = candidatePath.isAbsolute()
                ? candidatePath
                : pathGuard.resolve(candidatePath);
        return pathGuard.requireRegularFile(contained);
    }

    private static String materializationDiagnostic(Path root, Path candidatePath, IOException exception) {
        return new PublicDiagnosticPolicy(List.of(root)).render(
                new PublicDiagnosticPolicy.Diagnostic(
                        "CONTEXT_READ_REFUSED", "Candidat de contexte exclu sans lecture : "
                                + new PublicDiagnosticPolicy(List.of(root)).text(exception.getMessage()),
                        candidatePath, exception.getClass().getSimpleName()), root);
    }

    private static List<String> materializeLines(String content, Path relativePath) throws IOException {
        List<String> lines = content.lines()
                .limit(MAX_MATERIALIZED_SOURCE_LINES + 1L)
                .toList();
        if (lines.size() > MAX_MATERIALIZED_SOURCE_LINES) {
            throw new IOException("Trop de lignes à matérialiser pour " + relativePath
                    + " : limite " + MAX_MATERIALIZED_SOURCE_LINES);
        }
        return lines;
    }

    private static ContextFragment symbolFragment(
            Path relativePath,
            List<String> lines,
            int sourceLineCount,
            RankedCandidate candidate) {
        CodeSymbol symbol = candidate.candidate().symbol();
        if (!CodeSymbol.isWithinLineCount(symbol.startLine(), symbol.endLine(), sourceLineCount)) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Skipping invalid persisted symbol range {0}-{1} for {2} ({3} source line(s))",
                    symbol.startLine(),
                    symbol.endLine(),
                    relativePath,
                    sourceLineCount);
            return null;
        }
        int start = Math.max(1, symbol.startLine() - SYMBOL_CONTEXT_LINES);
        int end = Math.min(sourceLineCount, symbol.endLine() + SYMBOL_CONTEXT_LINES);
        return new ContextFragment(
                candidate.candidate().type(),
                relativePath,
                symbol.signature().isBlank() ? symbol.qualifiedName() : symbol.signature(),
                start,
                end,
                joinLines(lines, start, end),
                candidate.score(),
                candidate.components(),
                candidate.reasons());
    }

    private List<ContextFragment> fileFragments(
            Path relativePath,
            List<String> lines,
            String query,
            RankedCandidate candidate,
            int tokenBudget) {
        if (lines.isEmpty()) {
            return List.of();
        }

        String fullContent = String.join(System.lineSeparator(), lines);
        int fullFileThreshold = Math.max(120, Math.min(800, tokenBudget / 4));
        if (tokenEstimator.estimate(fullContent) <= fullFileThreshold) {
            return List.of(new ContextFragment(
                    candidate.candidate().type(),
                    relativePath,
                    null,
                    1,
                    lines.size(),
                    fullContent,
                    candidate.score(),
                    candidate.components(),
                    candidate.reasons()));
        }

        WindowSelection windows = queryRanges(lines, query);
        List<String> reasons = windowReasons(candidate.reasons(), windows);
        List<ContextFragment> fragments = new ArrayList<>(windows.ranges().size());
        for (LineRange range : windows.ranges()) {
            fragments.add(new ContextFragment(
                    candidate.candidate().type(),
                    relativePath,
                    null,
                    range.startLine(),
                    range.endLine(),
                    joinLines(lines, range.startLine(), range.endLine()),
                    candidate.score(),
                    candidate.components(),
                    reasons));
        }
        return List.copyOf(fragments);
    }

    /**
     * Ajoute le décompte des lignes, sans terme de la requête ni extrait. Comme les autres raisons, il n'est
     * servi qu'avec {@code explain} : {@link BudgetedContextSelector} retire les raisons sinon.
     */
    private static List<String> windowReasons(List<String> candidateReasons, WindowSelection windows) {
        if (windows.matchingLines() == 0) {
            return candidateReasons;
        }
        List<String> reasons = new ArrayList<>(candidateReasons);
        reasons.add("fenêtres : " + windows.retainedLines() + " ligne(s) retenue(s) sur " + windows.matchingLines());
        return List.copyOf(reasons);
    }

    private static WindowSelection queryRanges(List<String> lines, String query) {
        List<String> terms = queryTerms(query);
        List<ScoredLine> best = new ArrayList<>(MAX_QUERY_WINDOWS + 1);
        int matchingLines = 0;
        for (int index = 0; index < lines.size(); index++) {
            String normalizedLine = lines.get(index).toLowerCase(Locale.ROOT);
            long score = terms.stream().filter(normalizedLine::contains).count();
            if (score > 0) {
                matchingLines++;
                keepBest(best, new ScoredLine(index + 1, score));
            }
        }

        if (best.isEmpty()) {
            return new WindowSelection(
                    List.of(new LineRange(1, Math.min(lines.size(), FALLBACK_HEAD_LINES))), 0, 0);
        }
        List<LineRange> ranges = best.stream()
                .map(scored -> new LineRange(
                        Math.max(1, scored.line() - QUERY_WINDOW_LINES),
                        Math.min(lines.size(), scored.line() + QUERY_WINDOW_LINES)))
                .toList();
        return new WindowSelection(mergeRanges(ranges), matchingLines, best.size());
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

    private static List<String> queryTerms(String query) {
        return QueryStopWords.retainedTerms(QUERY_TERM_SEPARATOR.splitAsStream(query.toLowerCase(Locale.ROOT))
                .filter(term -> term.length() >= 2)
                .toList());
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

    private static String joinLines(List<String> lines, int startLine, int endLine) {
        return String.join(System.lineSeparator(), lines.subList(startLine - 1, endLine));
    }

    record MaterializationResult(List<ContextFragment> fragments, List<String> diagnostics) {
        MaterializationResult {
            fragments = List.copyOf(fragments);
            diagnostics = List.copyOf(diagnostics);
        }
    }

    private record LineRange(int startLine, int endLine) {
    }

    /** Ligne correspondante et sa note : nombre de termes retenus distincts qu'elle contient. */
    private record ScoredLine(int line, long score) {
    }

    /** Plages à servir, nombre de lignes correspondantes et nombre de lignes qui ont ouvert une fenêtre. */
    private record WindowSelection(List<LineRange> ranges, int matchingLines, int retainedLines) {
    }
}
