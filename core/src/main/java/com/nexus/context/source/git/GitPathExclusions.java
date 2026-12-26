package com.nexus.context.source.git;

import com.nexus.context.source.ContextDiscoveryBudget;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Politique d'exclusion des fichiers d'un projet, appliquée aux chemins que Git connaît : son historique
 * nomme aussi des fichiers que le scan écarte. La composition root fournit celle du scan.
 */
@FunctionalInterface
public interface GitPathExclusions {

    /** Ouvre la politique d'un projet ; ses lectures sont débitées de {@code budget}. */
    ExcludedFiles open(Path projectRoot, ContextDiscoveryBudget budget) throws IOException;

    /** Vrai si le fichier relatif au projet, présent ou disparu, est exclu. */
    @FunctionalInterface
    interface ExcludedFiles {
        boolean contains(Path relativeFile) throws IOException;
    }
}
