package com.nexus.index;

import java.util.Collections;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Compteurs de l'index canonique d'un projet.
 *
 * @param filesByLanguage nombre de fichiers par identifiant de langage, trié par identifiant ; la somme
 *         des nombres est {@code files}
 */
public record IndexStatistics(long files, long symbols, long relations, SortedMap<String, Long> filesByLanguage) {

    public IndexStatistics {
        filesByLanguage = Collections.unmodifiableSortedMap(new TreeMap<>(filesByLanguage));
        if (filesByLanguage.values().stream().mapToLong(Long::longValue).sum() != files) {
            throw new IllegalArgumentException("filesByLanguage must add up to files");
        }
    }

    /** Compteurs dont le total des fichiers est la somme des nombres par langage. */
    public static IndexStatistics of(Map<String, Long> filesByLanguage, long symbols, long relations) {
        return new IndexStatistics(
                filesByLanguage.values().stream().mapToLong(Long::longValue).sum(),
                symbols,
                relations,
                new TreeMap<>(filesByLanguage));
    }
}
