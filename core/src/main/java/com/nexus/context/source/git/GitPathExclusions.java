package com.nexus.context.source.git;

import com.nexus.context.source.ContextDiscoveryBudget;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Exclusions du scan, fournies par la composition root et appliquées aux chemins que nomme l'historique Git.
 */
@FunctionalInterface
public interface GitPathExclusions {

    /** Règles d'un projet, dont les lectures sont débitées de {@code budget}. */
    ExcludedFiles open(Path projectRoot, ContextDiscoveryBudget budget) throws IOException;

    /** Vrai si le fichier relatif au projet, présent ou disparu, est exclu. */
    @FunctionalInterface
    interface ExcludedFiles {
        boolean contains(Path relativeFile) throws IOException;
    }
}
