package com.nexus.context.source.git;

import com.nexus.paths.RepositoryPath;

import com.nexus.context.model.ContextFragment;
import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimitExceededException;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.errors.RepositoryNotFoundException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.nexus.context.source.git.GitContextFragments.*;
import static com.nexus.context.source.git.GitWorkingTreeContext.*;

/**
 * Provider Git local, borné et strictement en lecture seule.
 */
public final class LocalGitContextSourceProvider implements GitContextSourceProvider {

    static final int MAX_COMMITS = 50;
    static final int MAX_TARGET_HISTORY_PATHS = 5;
    static final int MAX_HISTORY_PER_PATH = 5;
    static final int MAX_CO_CHANGES = 8;
    static final int MAX_CHANGED_PATHS_PER_COMMIT = 2_000;
    static final int MAX_CUMULATIVE_CHANGED_PATHS = 10_000;
    static final int MAX_LOCAL_DIFF_CHARS = 6_000;
    static final int MAX_LOCAL_DIFF_BYTES = MAX_LOCAL_DIFF_CHARS * 4 + 1_024;

    static final String NEXUS_DIRECTORY = ".nexus";
    private static final Path GIT_HISTORY_WORK = Path.of(NEXUS_DIRECTORY, "git", "history");
    static final Path GIT_DIFF_WORK = Path.of(NEXUS_DIRECTORY, "git", "working-tree-diff");

    static final String FILTERED_OMITTED_PREFIX =
            "contexte Git partiel : statut et diff locaux omis pour ";
    static final String FILTERED_OMITTED_SUFFIX = " fichier(s) soumis à un filtre Git";
    static final String DIFF_OMITTED_PREFIX = "diff Git omis pour ";
    static final String DIFF_OMITTED_SUFFIX = " : version non redigeable";
    static final String COMMAND_REFUSED =
            "contexte Git partiel : statut et diff locaux omis, commande externe refusée";

    /** Recherche des candidats filtrés, injectable pour atteindre le refus d'exécution. */
    @FunctionalInterface
    interface FilterDetector {
        Set<String> filtered(Repository repository, Collection<String> gitTargets, ContextDiscoveryBudget budget)
                throws IOException;
    }

    private final GitPathExclusions exclusions;
    private final GitRepositoryLocator repositoryLocator;
    private final FilterDetector filterDetector;

    public LocalGitContextSourceProvider(GitPathExclusions exclusions) {
        this(exclusions, GitRepositoryLocator.system());
    }

    LocalGitContextSourceProvider(GitPathExclusions exclusions, GitRepositoryLocator repositoryLocator) {
        this(exclusions, repositoryLocator, GitFilteredTargets::of);
    }

    LocalGitContextSourceProvider(
            GitPathExclusions exclusions,
            GitRepositoryLocator repositoryLocator,
            FilterDetector filterDetector) {
        this.filterDetector = Objects.requireNonNull(filterDetector, "filterDetector");
        this.exclusions = Objects.requireNonNull(exclusions, "exclusions");
        this.repositoryLocator = Objects.requireNonNull(repositoryLocator, "repositoryLocator");
    }

    @Override
    public String id() {
        return "local-git";
    }

    @Override
    public GitContextResult discover(GitContextQuery query) throws IOException {
        Set<String> requestedTargets = normalizedTargets(query.targetPaths());
        List<String> diagnostics = new ArrayList<>();
        HistoryScan scan = new HistoryScan();
        try {
            ServablePaths servable = new ServablePaths(
                    exclusions.open(query.project().rootPath(), query.discoveryBudget()));
            Set<String> projectTargets = servable.retain(requestedTargets);
            if (projectTargets.isEmpty()) {
                return new GitContextResult(List.of(), true, true, 0, 0, 0, List.of());
            }
            try (Repository repository = repositoryLocator.open(query.project().rootPath());
                 Git git = new Git(repository);
                 RevWalk revWalk = new RevWalk(repository)) {
                TargetMapping targets = targetMapping(repository, query, projectTargets);
                scanHistory(git, revWalk, repository, query, targets, servable, scan);
                return assemble(git, query, targets, scan, diagnostics);
            }
        } catch (ContextDiscoveryLimitExceededException limitExceeded) {
            throw limitExceeded;
        } catch (RepositoryNotFoundException exception) {
            return GitContextResult.unavailable("aucun repository Git local détecté");
        } catch (GitRepositoryLocator.RejectedParentRepositoryException exception) {
            return GitContextResult.unavailable(GitRepositoryLocator.PARENT_REPOSITORY_REJECTED);
        } catch (Exception exception) {
            diagnostics.add("contexte Git indisponible : " + failureDescription(exception));
            return new GitContextResult(List.of(), true, false, scan.commitsInspected, 0, 0, diagnostics);
        }
    }

    private static TargetMapping targetMapping(Repository repository, GitContextQuery query,
                                               Set<String> projectTargets) throws IOException {
        String projectPrefix = projectPrefix(repository, query.project().rootPath());
        Map<String, String> projectPathByGitTarget = new LinkedHashMap<>();
        for (String projectTarget : projectTargets) {
            projectPathByGitTarget.put(toGitPath(projectPrefix, projectTarget), projectTarget);
        }
        return new TargetMapping(projectPrefix, projectTargets, projectPathByGitTarget);
    }

    private static void scanHistory(
            Git git,
            RevWalk revWalk,
            Repository repository,
            GitContextQuery query,
            TargetMapping targets,
            ServablePaths servable,
            HistoryScan scan) throws IOException, GitAPIException {
        for (RevCommit commit : git.log().setMaxCount(MAX_COMMITS).call()) {
            query.discoveryBudget().checkpoint();
            query.discoveryBudget().candidate(GIT_HISTORY_WORK);
            scan.commitsInspected++;
            if (commit.getParentCount() == 0) {
                continue;
            }

            RevCommit parent = revWalk.parseCommit(commit.getParent(0).getId());
            Set<String> changedGitPaths = changedPaths(repository, parent, commit, query);
            scan.countChangedPaths(changedGitPaths.size());
            Set<String> touchedGitTargets = intersection(changedGitPaths, targets.gitTargets());
            if (!touchedGitTargets.isEmpty()) {
                recordCommit(commit, changedGitPaths, touchedGitTargets, targets, servable, scan);
            }
        }
    }

    private static void recordCommit(
            RevCommit commit,
            Set<String> changedGitPaths,
            Set<String> touchedGitTargets,
            TargetMapping targets,
            ServablePaths servable,
            HistoryScan scan) throws IOException {
        List<String> changedProjectPaths = servable.retain(changedGitPaths.stream()
                        .map(path -> toProjectPath(targets.projectPrefix(), path))
                        .filter(Objects::nonNull)
                        .toList())
                .stream()
                .sorted()
                .toList();
        CommitSummary summary = new CommitSummary(
                commit.getId().abbreviate(8).name(),
                Objects.requireNonNull(
                        commit.getCommitterIdent(),
                        "Git commit without committer identity")
                        .getWhenAsInstant(),
                commit.getShortMessage(),
                changedProjectPaths);
        scan.related.add(summary);

        for (String gitTarget : touchedGitTargets) {
            List<CommitSummary> fileHistory = scan.history.computeIfAbsent(
                    targets.projectPathByGitTarget().get(gitTarget),
                    ignored -> new ArrayList<>());
            if (fileHistory.size() < MAX_HISTORY_PER_PATH) {
                fileHistory.add(summary);
            }
        }

        for (String projectPath : changedProjectPaths) {
            if (!targets.projectTargets().contains(projectPath)) {
                scan.coChanges.merge(projectPath, 1, Integer::sum);
            }
        }
    }

    private GitContextResult assemble(
            Git git,
            GitContextQuery query,
            TargetMapping targets,
            HistoryScan scan,
            List<String> diagnostics) throws IOException, GitAPIException {
        List<ContextFragment> fragments = new ArrayList<>();
        addRecentCommitsFragment(fragments, scan.related, targets.projectTargets());
        addHistoryFragment(fragments, scan.history);
        addUnfilteredWorkingTree(fragments, git, query, targets, diagnostics);
        int coChangeLinks = addCoChangesFragment(fragments, scan.coChanges);

        return new GitContextResult(
                fragments,
                true,
                true,
                scan.commitsInspected,
                scan.related.size(),
                coChangeLinks,
                diagnostics);
    }

    /**
     * Statut et diff des seuls candidats sans filtre Git. Aucun appel s'il n'en reste pas : sans
     * chemin, JGit calculerait le statut de tout le dépôt.
     */
    private void addUnfilteredWorkingTree(
            List<ContextFragment> fragments,
            Git git,
            GitContextQuery query,
            TargetMapping targets,
            List<String> diagnostics) throws IOException, GitAPIException {
        try {
            Set<String> filtered = filterDetector.filtered(
                    git.getRepository(), targets.gitTargets(), query.discoveryBudget());
            if (!filtered.isEmpty()) {
                diagnostics.add(FILTERED_OMITTED_PREFIX + filtered.size() + FILTERED_OMITTED_SUFFIX);
            }
            Map<String, String> unfiltered = new LinkedHashMap<>(targets.projectPathByGitTarget());
            unfiltered.keySet().removeAll(filtered);
            if (unfiltered.isEmpty()) {
                return;
            }
            addWorkingTreeFragment(
                    fragments,
                    git,
                    targetStatus(git, unfiltered.keySet()),
                    unfiltered,
                    targets.projectPrefix(),
                    query,
                    diagnostics);
        } catch (GitAPIException | RuntimeException failure) {
            if (!NonExecutingFileSystem.isRefusal(failure)) {
                throw failure;
            }
            diagnostics.add(COMMAND_REFUSED);
        }
    }

    private static Set<String> changedPaths(
            Repository repository,
            RevCommit parent,
            RevCommit commit,
            GitContextQuery query) throws IOException {
        Set<String> changed = new LinkedHashSet<>();
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.addTree(parent.getTree());
            walk.addTree(commit.getTree());
            walk.setRecursive(true);
            walk.setFilter(TreeFilter.ANY_DIFF);
            while (walk.next()) {
                query.discoveryBudget().visit(GIT_HISTORY_WORK);
                changed.add(walk.getPathString());
                if (changed.size() > MAX_CHANGED_PATHS_PER_COMMIT) {
                    throw new ContextDiscoveryLimitExceededException(
                            "Budget Git dépassé: un commit contient plus de "
                                    + MAX_CHANGED_PATHS_PER_COMMIT + " chemins modifiés");
                }
            }
        }
        return changed;
    }

    private static Set<String> normalizedTargets(List<Path> paths) {
        Set<String> targets = new LinkedHashSet<>();
        for (Path path : paths) {
            String normalized = RepositoryPath.encode(path.normalize());
            if (!normalized.isBlank() && !normalized.startsWith("../")) {
                targets.add(normalized);
            }
        }
        return targets;
    }

    private static String projectPrefix(Repository repository, Path projectRoot) throws IOException {
        if (repository.isBare()) {
            throw new IOException("Le contexte Git nécessite un worktree local");
        }
        Path workTree = repository.getWorkTree().toPath().toRealPath();
        Path root = projectRoot.toRealPath();
        if (!root.startsWith(workTree)) {
            throw new IOException("La racine projet est hors du worktree Git détecté");
        }
        return RepositoryPath.encode(workTree.relativize(root));
    }

    private static String toGitPath(String projectPrefix, String projectPath) {
        return projectPrefix.isBlank() ? projectPath : projectPrefix + "/" + projectPath;
    }

    private static String toProjectPath(String projectPrefix, String gitPath) {
        if (gitPath == null || DiffEntry.DEV_NULL.equals(gitPath)) {
            return null;
        }
        if (projectPrefix.isBlank()) {
            return gitPath;
        }
        String prefix = projectPrefix + "/";
        return gitPath.startsWith(prefix) ? gitPath.substring(prefix.length()) : null;
    }

    private static Set<String> intersection(Set<String> left, Set<String> right) {
        Set<String> result = new LinkedHashSet<>();
        for (String value : left) {
            if (right.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }

    /** Diagnostic d'échec : le nom simple du type, suivi du message quand il existe. */
    private static String failureDescription(Exception exception) {
        String message = exception.getMessage();
        String type = exception.getClass().getSimpleName();
        return message == null || message.isBlank() ? type : type + ": " + message;
    }

    /** Chemins du projet que le scan retiendrait : les autres ne sont ni lus, ni nommés. */
    private static final class ServablePaths {

        private final GitPathExclusions.ExcludedFiles excluded;
        private final Map<String, Boolean> decisions = new HashMap<>();

        private ServablePaths(GitPathExclusions.ExcludedFiles excluded) {
            this.excluded = excluded;
        }

        Set<String> retain(Collection<String> projectPaths) throws IOException {
            Set<String> retained = new LinkedHashSet<>();
            for (String projectPath : projectPaths) {
                Boolean servable = decisions.get(projectPath);
                if (servable == null) {
                    servable = isServable(projectPath);
                    decisions.put(projectPath, servable);
                }
                if (Boolean.TRUE.equals(servable)) {
                    retained.add(projectPath);
                }
            }
            return retained;
        }

        private boolean isServable(String projectPath) throws IOException {
            Path relativeFile;
            try {
                relativeFile = new RepositoryPath(projectPath).toPath(FileSystems.getDefault());
            } catch (IllegalArgumentException notRepresentable) {
                return false;
            }
            return !excluded.contains(relativeFile);
        }
    }

    /** Cibles du projet et leur écriture dans le repository Git (le projet peut être un sous-dossier). */
    private record TargetMapping(
            String projectPrefix,
            Set<String> projectTargets,
            Map<String, String> projectPathByGitTarget) {

        Set<String> gitTargets() {
            return projectPathByGitTarget.keySet();
        }
    }

    /** État accumulé pendant le parcours de l'historique, conservé pour le diagnostic d'un échec partiel. */
    private static final class HistoryScan {

        final List<CommitSummary> related = new ArrayList<>();
        final Map<String, List<CommitSummary>> history = new LinkedHashMap<>();
        final Map<String, Integer> coChanges = new HashMap<>();
        int commitsInspected;
        private int cumulativeChangedPaths;

        void countChangedPaths(int count) throws ContextDiscoveryLimitExceededException {
            cumulativeChangedPaths += count;
            if (cumulativeChangedPaths > MAX_CUMULATIVE_CHANGED_PATHS) {
                throw new ContextDiscoveryLimitExceededException(
                        "Budget Git dépassé: plus de " + MAX_CUMULATIVE_CHANGED_PATHS
                                + " chemins modifiés dans la fenêtre d'historique");
            }
        }
    }
}
