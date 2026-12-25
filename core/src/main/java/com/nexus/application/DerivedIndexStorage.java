package com.nexus.application;

import com.nexus.config.LogText;
import com.nexus.config.NexusPaths;
import com.nexus.persistence.PersistenceException;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRepository;
import com.nexus.search.SearchIndex;
import com.nexus.search.semantic.SemanticSearchIndex;
import com.nexus.security.PrivateStorageDeletion;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Répertoires dérivés des projets sous {@code NEXUS_HOME} (index, workspace JDT LS) : retrait et signalement des
 * orphelins. Les chemins viennent toujours de {@link NexusPaths} et d'un identifiant de projet.
 */
final class DerivedIndexStorage {

    private static final System.Logger LOGGER = System.getLogger(DerivedIndexStorage.class.getName());
    static final int MAX_REPORTED_ORPHANS = 10;

    private final NexusPaths paths;
    private final SearchIndex searchIndex;
    private final SemanticSearchIndex semanticSearchIndex;

    DerivedIndexStorage(NexusPaths paths, SearchIndex searchIndex, SemanticSearchIndex semanticSearchIndex) {
        this.paths = Objects.requireNonNull(paths, "paths");
        this.searchIndex = Objects.requireNonNull(searchIndex, "searchIndex");
        this.semanticSearchIndex = Objects.requireNonNull(semanticSearchIndex, "semanticSearchIndex");
    }

    /** Refuse avant toute suppression un répertoire dérivé symbolique ; ne modifie rien. */
    void requireRemovable(ProjectDescriptor project) throws IOException {
        try {
            PrivateStorageDeletion.requireDeletable(paths, paths.projectLuceneIndex(project.id()));
            PrivateStorageDeletion.requireDeletable(paths, paths.projectSemanticLuceneIndex(project.id()));
            PrivateStorageDeletion.requireDeletable(paths, jdtWorkspace(project));
        } catch (IOException refusal) {
            throw new IOException("Le projet " + project.id() + " n'est pas retiré et rien n'est supprimé : "
                    + refusal.getMessage(), refusal);
        }
    }

    /**
     * Ferme les readers en cache et supprime les index dérivés du projet, puis son workspace JDT LS
     * si aucun projet encore enregistré n'a la même racine canonique ; un registre illisible à cette
     * étape fait garder le workspace. Le répertoire du projet est
     * supprimé après ses index : il peut contenir un index sémantique construit par une exécution
     * antérieure alors que la recherche sémantique est maintenant désactivée. Chaque étape est
     * tentée.
     *
     * @throws IOException si une étape échoue : le message nomme les répertoires qui restent, relatifs
     *         à {@code NEXUS_HOME}, la cause est le premier échec
     */
    void remove(ProjectDescriptor project, ProjectRepository projectRepository) throws IOException {
        UUID projectId = project.id();
        Path indexes = paths.projectIndexDirectory(projectId);
        Path workspace = jdtWorkspace(project);
        IOException indexFailure = null;
        indexFailure = attempt(indexFailure, () -> searchIndex.delete(projectId));
        indexFailure = attempt(indexFailure, () -> semanticSearchIndex.delete(projectId));
        indexFailure = attempt(indexFailure, () -> PrivateStorageDeletion.deleteDirectory(paths, indexes));
        IOException workspaceFailure = attempt(null, () -> removeWorkspace(workspace, projectRepository));
        if (indexFailure == null && workspaceFailure == null) {
            return;
        }
        List<String> left = new ArrayList<>();
        if (indexFailure != null) {
            left.add(PrivateStorageDeletion.publicName(paths, indexes));
        }
        if (workspaceFailure != null) {
            left.add(PrivateStorageDeletion.publicName(paths, workspace));
        }
        IOException first = indexFailure == null ? workspaceFailure : indexFailure;
        if (first != workspaceFailure && workspaceFailure != null) {
            first.addSuppressed(workspaceFailure);
        }
        throw new IOException("Le projet " + projectId + " est retiré, mais une partie de ses données dérivées"
                + " n'a pas pu être supprimée : fermez les processus NEXUS qui les lisent, puis supprimez "
                + String.join(" et ", left), first);
    }

    private void removeWorkspace(Path workspace, ProjectRepository projectRepository) throws IOException {
        List<ProjectDescriptor> remaining;
        try {
            remaining = projectRepository.findAll();
        } catch (PersistenceException unreadable) {
            throw new IOException("Registre illisible : workspace JDT LS conservé", unreadable);
        }
        if (remaining.stream().map(this::jdtWorkspace).noneMatch(workspace::equals)) {
            PrivateStorageDeletion.deleteDirectory(paths, workspace);
        }
    }

    /** Le lanceur JDT LS nomme le workspace d'après le chemin réel de la racine ; une racine absente garde le sien. */
    private Path jdtWorkspace(ProjectDescriptor project) {
        Path root = project.rootPath();
        try {
            root = root.toRealPath();
        } catch (IOException missing) {
            // La racine enregistrée est déjà le chemin réel relevé à l'enregistrement.
        }
        return paths.jdtWorkspacesDirectory().resolve(NexusPaths.jdtWorkspaceName(root));
    }

    private static IOException attempt(IOException previous, IoOperation operation) {
        try {
            operation.run();
            return previous;
        } catch (IOException exception) {
            if (previous == null) {
                return exception;
            }
            previous.addSuppressed(exception);
            return previous;
        }
    }

    /**
     * Signale les répertoires d'index sans projet enregistré, laissés par un retrait interrompu. Ils
     * n'ont aucun effet fonctionnel et ne sont pas supprimés ici.
     */
    void reportOrphans(ProjectRepository projectRepository) {
        try {
            // Les répertoires sont lus avant le registre : un projet enregistré puis indexé entre les
            // deux lectures n'est jamais pris pour un orphelin.
            Set<UUID> orphans = indexedProjectIds();
            if (orphans.isEmpty()) {
                return;
            }
            projectRepository.findByIds(List.copyOf(orphans)).stream()
                    .map(ProjectDescriptor::id).forEach(orphans::remove);
            if (!orphans.isEmpty()) {
                LOGGER.log(System.Logger.Level.WARNING, orphans.size()
                        + " répertoire(s) d'index sans projet enregistré dans NEXUS_HOME/indexes,"
                        + " sans effet et supprimables : "
                        + orphans.stream().limit(MAX_REPORTED_ORPHANS).map(UUID::toString)
                                .collect(Collectors.joining(", "))
                        + (orphans.size() > MAX_REPORTED_ORPHANS ? ", …" : ""));
            }
        } catch (IOException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Impossible de lister les répertoires d'index", LogText.sanitized(failure));
        }
    }

    private Set<UUID> indexedProjectIds() throws IOException {
        Set<UUID> identifiers = new TreeSet<>();
        Path indexes = paths.indexesDirectory();
        if (!Files.isDirectory(indexes, LinkOption.NOFOLLOW_LINKS)) {
            return identifiers;
        }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(indexes)) {
            for (Path child : children) {
                projectId(child.getFileName().toString()).ifPresent(identifiers::add);
            }
        } catch (DirectoryIteratorException iteration) {
            throw iteration.getCause();
        }
        return identifiers;
    }

    private static Optional<UUID> projectId(String name) {
        try {
            UUID identifier = UUID.fromString(name);
            return identifier.toString().equals(name) ? Optional.of(identifier) : Optional.empty();
        } catch (IllegalArgumentException notAnIdentifier) {
            return Optional.empty();
        }
    }

    @FunctionalInterface
    private interface IoOperation {
        void run() throws IOException;
    }
}
