package com.nexus.context.source.git;

import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import java.util.Set;

/**
 * Chemins exacts et leurs répertoires parents, là où {@code PathFilterGroup} filtre par préfixe : un
 * répertoire suivi {@code deploy/} remplacé par un fichier {@code deploy} servirait le contenu supprimé de
 * tout ce répertoire.
 */
final class ExactPaths extends TreeFilter {
    private final Set<String> paths;

    ExactPaths(Set<String> paths) {
        this.paths = paths;
    }

    @Override
    public boolean include(TreeWalk walk) {
        String path = walk.getPathString();
        return paths.contains(path)
                || (walk.isSubtree() && paths.stream().anyMatch(target -> target.startsWith(path + "/")));
    }

    @Override
    public boolean shouldBeRecursive() {
        return true;
    }

    @Override
    public TreeFilter clone() {
        return this;
    }
}
