package com.nexus.index;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * État d'un index par rapport aux fichiers courants de son projet.
 *
 * <p>La comparaison porte sur les éléments de l'indexation incrémentale : chemin repository et
 * SHA-256 des fichiers retenus par le scan. Des nombres seulement, jamais de chemin.</p>
 *
 * @param stale vrai si et seulement si au moins un des trois nombres est non nul
 * @param lastIndexedAt date de la dernière indexation réussie
 */
public record IndexFreshness(
        boolean stale,
        int addedFiles,
        int changedFiles,
        int removedFiles,
        Instant lastIndexedAt) {

    public IndexFreshness {
        if (addedFiles < 0 || changedFiles < 0 || removedFiles < 0) {
            throw new IllegalArgumentException("file counts must not be negative");
        }
        if (stale != (addedFiles > 0 || changedFiles > 0 || removedFiles > 0)) {
            throw new IllegalArgumentException("stale must match the file counts");
        }
    }

    /** Compare le scan courant aux fichiers indexés, sans rien écrire. */
    public static IndexFreshness compare(
            List<ScannedFile> scannedFiles, Map<String, IndexedFile> indexedFiles, Instant lastIndexedAt) {
        int added = 0;
        int changed = 0;
        for (ScannedFile scanned : scannedFiles) {
            IndexedFile indexed = indexedFiles.get(scanned.relativePath());
            if (indexed == null) {
                added++;
            } else if (!indexed.contentHash().equals(scanned.contentHash())) {
                changed++;
            }
        }
        // Un chemin repository est unique dans un scan : les fichiers scannés non ajoutés sont indexés.
        int removed = indexedFiles.size() - (scannedFiles.size() - added);
        return new IndexFreshness(
                added > 0 || changed > 0 || removed > 0, added, changed, removed, lastIndexedAt);
    }
}
