package com.nexus.context.source.git;

import com.nexus.context.source.ContextDiscoveryBudget;
import org.eclipse.jgit.attributes.Attribute;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * Candidats soumis à un filtre Git : leur statut et leur diff ne sont pas demandés à JGit.
 *
 * <p>L'attribut {@code filter} est lu répertoire de travail d'abord, puis index d'abord : JGit
 * applique un attribut présent seulement dans l'index. Lire un attribut ne lance rien.</p>
 */
final class GitFilteredTargets {

    private static final Path WORK = Path.of(".nexus", "git", "filter-attributes");
    private static final String FILTER = "filter";

    private GitFilteredTargets() {
    }

    /**
     * @param gitTargets chemins relatifs au répertoire de travail
     * @return les chemins dont l'attribut {@code filter} a une valeur, triés
     */
    static Set<String> of(Repository repository, Collection<String> gitTargets, ContextDiscoveryBudget budget)
            throws IOException {
        Set<String> filtered = new TreeSet<>();
        if (gitTargets.isEmpty()) {
            return filtered;
        }
        Set<String> targets = Set.copyOf(gitTargets);
        collect(repository, targets, TreeWalk.OperationType.CHECKIN_OP, budget, filtered);
        collect(repository, targets, TreeWalk.OperationType.CHECKOUT_OP, budget, filtered);
        return Collections.unmodifiableSet(filtered);
    }

    private static void collect(
            Repository repository,
            Set<String> targets,
            TreeWalk.OperationType operation,
            ContextDiscoveryBudget budget,
            Set<String> filtered) throws IOException {
        try (TreeWalk walk = new TreeWalk(repository); RevWalk revWalk = new RevWalk(repository)) {
            walk.setOperationType(operation);
            int indexTree = walk.addTree(new DirCacheIterator(repository.readDirCache()));
            FileTreeIterator workingTree = new FileTreeIterator(repository);
            walk.addTree(workingTree);
            workingTree.setDirCacheIterator(walk, indexTree);
            // Un fichier retiré de l'index n'existe plus que dans HEAD.
            ObjectId head = repository.resolve(Constants.HEAD);
            if (head != null) {
                walk.addTree(revWalk.parseCommit(head).getTree());
            }
            walk.setFilter(new ExactPaths(targets));
            walk.setRecursive(true);
            while (walk.next()) {
                budget.visit(WORK);
                String path = walk.getPathString();
                if (!targets.contains(path)) {
                    continue;
                }
                Attribute attribute = walk.getAttributes().get(FILTER);
                if (attribute != null && attribute.getState() == Attribute.State.CUSTOM) {
                    filtered.add(path);
                }
            }
        }
    }
}
