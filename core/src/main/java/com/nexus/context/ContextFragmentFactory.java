package com.nexus.context;

import com.nexus.context.QueryWindowSelector.WindowSelection;
import com.nexus.context.model.ContextFragment;
import com.nexus.index.CodeSymbol;
import com.nexus.project.ProjectDescriptor;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.LineRange;
import com.nexus.security.ProjectPathGuard;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.SafeFileIO;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import com.nexus.token.TokenEstimator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
 * termes distincts de la requête ({@link QueryWindowSelector}), ou, sans ligne
 * correspondante, la plage de leur segment sémantique. Les secrets
 * à forte confiance sont expurgés avant la construction des fragments retournés.</p>
 */
public final class ContextFragmentFactory {

    private static final System.Logger LOGGER = System.getLogger(ContextFragmentFactory.class.getName());
    private static final int SYMBOL_CONTEXT_LINES = 2;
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

        Map<Path, List<RankedCandidate>> byPath = new LinkedHashMap<>();
        for (RankedCandidate candidate : rankedCandidates) {
            byPath.computeIfAbsent(candidate.candidate().path(), ignored -> new ArrayList<>())
                    .add(candidate);
        }
        return new Materialization(project, query, tokenBudget, materializationBudget).run(byPath);
    }

    /** Une matérialisation : les candidats sont lus dans l'ordre du classement. */
    private final class Materialization {

        private final Path root;
        private final ProjectPathGuard pathGuard;
        private final int tokenBudget;
        private final ContextMaterializationBudget budget;
        private final QueryWindowSelector windowSelector;
        private final List<ContextFragment> fragments = new ArrayList<>();
        private final List<String> diagnostics = new ArrayList<>();
        private final List<Path> oversized = new ArrayList<>();

        private Materialization(ProjectDescriptor project, String query, int tokenBudget,
                ContextMaterializationBudget budget) throws IOException {
            this.root = project.rootPath();
            this.pathGuard = new ProjectPathGuard(root);
            this.tokenBudget = tokenBudget;
            this.budget = budget;
            this.windowSelector = new QueryWindowSelector(query);
        }

        private MaterializationResult run(Map<Path, List<RankedCandidate>> byPath) {
            int remaining = byPath.size();
            for (Map.Entry<Path, List<RankedCandidate>> entry : byPath.entrySet()) {
                Path candidatePath = entry.getKey();
                try {
                    addFragments(candidatePath, entry.getValue());
                } catch (OversizedSecretException exception) {
                    report("CONTEXT_REDACTION_LIMIT",
                            "Candidat de contexte exclu : " + OversizedSecretException.PUBLIC_REASON,
                            candidatePath, exception);
                } catch (ContextMaterializationLimitExceededException exhausted) {
                    reportUnread(remaining, candidatePath, exhausted);
                    break;
                } catch (IOException exception) {
                    reportRefusal("", candidatePath, exception);
                }
                remaining--;
            }
            if (!oversized.isEmpty()) {
                reportUnread(oversized.size(), oversized.getFirst(), new ContextMaterializationLimitExceededException(
                        "taille supérieure au reste du budget d'octets"));
            }
            diagnostics.addAll(windowSelector.diagnostics());
            return new MaterializationResult(fragments, diagnostics);
        }

        private void addFragments(Path candidatePath, List<RankedCandidate> candidates) throws IOException {
            Path absolutePath = requireReadableCandidate(pathGuard, candidatePath);
            if (Files.size(absolutePath) > budget.remainingBytes()) {
                // Un candidat plus petit, moins bien classé, peut encore tenir dans le reste.
                oversized.add(candidatePath);
                return;
            }
            Path relativePath = pathGuard.root().relativize(absolutePath);
            String source = budget.readTextNoFollow(absolutePath);
            requireLineLimit(source, relativePath);
            List<String> lines = SensitiveContentRedactor.redact(source).lines().toList();
            List<RankedCandidate> symbolCandidates = candidates.stream()
                    .filter(candidate -> candidate.candidate().symbol() != null)
                    .toList();
            if (symbolCandidates.isEmpty()) {
                fragments.addAll(fileFragments(
                        relativePath, lines, candidates.getFirst(), semanticRange(relativePath, lines, candidates),
                        tokenBudget, windowSelector, budget));
                return;
            }
            for (RankedCandidate candidate : symbolCandidates) {
                ContextFragment fragment = symbolFragment(relativePath, lines, lines.size(), candidate);
                if (fragment != null) {
                    fragments.add(fragment);
                }
            }
        }

        private void reportUnread(int count, Path candidatePath, IOException cause) {
            reportRefusal(count + " candidat(s) non lu(s), à partir de celui-ci. ", candidatePath, cause);
        }

        private void reportRefusal(String prefix, Path candidatePath, IOException cause) {
            report("CONTEXT_READ_REFUSED", "Candidat de contexte exclu sans lecture : " + prefix
                    + new PublicDiagnosticPolicy(List.of(root)).text(cause.getMessage()), candidatePath, cause);
        }

        private void report(String code, String message, Path candidatePath, Exception cause) {
            String diagnostic = new PublicDiagnosticPolicy(List.of(root)).render(
                    new PublicDiagnosticPolicy.Diagnostic(
                            code, message, candidatePath, cause.getClass().getSimpleName()), root);
            diagnostics.add(diagnostic);
            LOGGER.log(System.Logger.Level.WARNING, diagnostic);
        }
    }

    private static Path requireReadableCandidate(ProjectPathGuard pathGuard, Path candidatePath) throws IOException {
        Path contained = candidatePath.isAbsolute()
                ? candidatePath
                : pathGuard.resolve(candidatePath);
        return pathGuard.requireRegularFile(contained);
    }

    /** Compté avant la redaction, qui conserve le nombre de lignes et coûte bien plus cher. */
    private static void requireLineLimit(String source, Path relativePath) throws IOException {
        if (source.lines().limit(MAX_MATERIALIZED_SOURCE_LINES + 1L).count() > MAX_MATERIALIZED_SOURCE_LINES) {
            throw new IOException("Trop de lignes à matérialiser pour " + relativePath
                    + " : limite " + MAX_MATERIALIZED_SOURCE_LINES);
        }
    }

    /**
     * Plage sémantique du candidat le mieux classé qui en porte une, ou {@code null}. Une plage qui dépasse le
     * contenu courant date d'un autre contenu : elle est ignorée. Le segment d'un fichier vide porte la plage 1-1.
     */
    private static LineRange semanticRange(Path relativePath, List<String> lines, List<RankedCandidate> candidates) {
        LineRange range = candidates.stream()
                .map(candidate -> candidate.candidate().semanticRange())
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        if (range == null || range.endLine() <= Math.max(1, lines.size())) {
            return range;
        }
        LOGGER.log(
                System.Logger.Level.WARNING,
                "Skipping stale semantic range {0}-{1} for {2} ({3} source line(s))",
                range.startLine(),
                range.endLine(),
                relativePath,
                lines.size());
        return null;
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
            RankedCandidate candidate,
            LineRange semanticRange,
            int tokenBudget,
            QueryWindowSelector windowSelector,
            ContextMaterializationBudget materializationBudget) throws ContextMaterializationLimitExceededException {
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

        WindowSelection windows = windowSelector.select(lines, semanticRange, relativePath, materializationBudget);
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

    private static String joinLines(List<String> lines, int startLine, int endLine) {
        return String.join(System.lineSeparator(), lines.subList(startLine - 1, endLine));
    }

    record MaterializationResult(List<ContextFragment> fragments, List<String> diagnostics) {
        MaterializationResult {
            fragments = List.copyOf(fragments);
            diagnostics = List.copyOf(diagnostics);
        }
    }
}
