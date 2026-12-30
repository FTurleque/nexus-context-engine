package com.nexus.architecture;

import java.util.Arrays;
import java.util.Collections;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Matrice complète des sens de dépendance entre packages de production du cœur (ARCH-0092, qui complète
 * ARCH-0076) : pour chaque package, l'ensemble fermé des packages {@code com.nexus} qu'il peut référencer,
 * importés ou pleinement qualifiés.
 *
 * <p>Les noms sont écrits sans le préfixe {@value #ROOT}. Le tableau de l'ADR est tenu à la main et
 * contrôlé contre cette table par {@code CoreArchitectureTest}. Une nouvelle arête se déclare ici et dans
 * l'ADR ; un nouveau package se range ici avant d'être référencé.</p>
 */
final class CoreDependencyMatrix {

    static final String ROOT = "com.nexus.";
    /** Composition root : référence tous les packages sauf les points d'entrée CLI. */
    static final String APPLICATION = ROOT + "application";
    /** Point d'entrée CLI : seul package à référencer {@code application}, jamais référencé. */
    static final String CLI = ROOT + "cli";

    /** Adaptateurs techniques du cœur : référencés par la seule composition, sauf arête nommée. */
    static final SortedSet<String> TECHNICAL_ADAPTERS = names(
            "persistence.sqlite", "search.lucene", "search.semantic.lucene", "search.semantic.ollama",
            "index.jdt", "index.scip", "index.minos");

    /**
     * Arêtes autorisées nommément (ARCH-0092, « Matrice des sens »), hors du schéma en couches :
     * {@code package -> package}. La seule qui vise un adaptateur technique sans venir de la composition est
     * {@code search.semantic.lucene -> search.lucene}.
     */
    static final SortedSet<String> NAMED_EDGES = new TreeSet<>(Arrays.asList(
            ROOT + "context -> " + ROOT + "index",
            ROOT + "index.jdt -> " + ROOT + "index.scan",
            ROOT + "index.minos -> " + ROOT + "index.scan",
            ROOT + "search.semantic.lucene -> " + ROOT + "search.lucene"));

    private static final SortedMap<String, SortedSet<String>> ENTRIES = build();

    private CoreDependencyMatrix() {
    }

    /** Copie modifiable de la matrice : {@code package -> packages autorisés}, noms complets. */
    static SortedMap<String, SortedSet<String>> entries() {
        SortedMap<String, SortedSet<String>> copy = new TreeMap<>();
        ENTRIES.forEach((pkg, allowed) -> copy.put(pkg, new TreeSet<>(allowed)));
        return copy;
    }

    private static SortedMap<String, SortedSet<String>> build() {
        SortedMap<String, SortedSet<String>> matrix = new TreeMap<>();
        // Fondations : ne dépendent que d'autres fondations.
        put(matrix, "config");
        put(matrix, "paths");
        put(matrix, "project");
        put(matrix, "token");
        put(matrix, "persistence");
        put(matrix, "security.redaction", "paths");
        put(matrix, "security", "config", "paths", "security.redaction");
        // Politique d'exclusion : package feuille hors du scan d'indexation.
        put(matrix, "scan.rules", "paths", "security");
        // Modèle et ports d'indexation.
        put(matrix, "index", "paths", "security", "security.redaction");
        put(matrix, "index.java", "index", "paths", "security");
        put(matrix, "index.markdown", "index");
        put(matrix, "index.scan", "index", "paths", "scan.rules", "security");
        put(matrix, "index.lock", "config", "index", "security");
        put(matrix, "index.service",
                "index", "index.lock", "index.scan", "project", "search", "security", "security.redaction");
        // Fournisseurs de code (adaptateurs techniques).
        put(matrix, "index.jdt", "config", "index", "index.scan", "paths", "security");
        put(matrix, "index.minos", "index", "index.scan", "paths", "security");
        put(matrix, "index.scip", "index", "paths", "security");
        // Stockage canonique (adaptateur technique).
        put(matrix, "persistence.sqlite", "config", "index", "persistence", "project", "security");
        // Recherche et ranking.
        put(matrix, "search.candidate", "index", "project");
        put(matrix, "ranking", "search.candidate");
        put(matrix, "ranking.graph", "config", "index", "paths", "project", "search.candidate");
        put(matrix, "search", "config", "index", "paths", "project", "ranking", "search.candidate");
        put(matrix, "search.lucene",
                "config", "index", "paths", "project", "search", "search.candidate", "security",
                "security.redaction");
        put(matrix, "search.semantic",
                "index", "paths", "project", "search", "search.candidate", "security.redaction");
        put(matrix, "search.semantic.lucene", "config", "index", "search.lucene", "search.semantic", "security");
        put(matrix, "search.semantic.ollama", "search.semantic");
        // Contexte et sources de contexte.
        put(matrix, "context.model", "search.candidate");
        put(matrix, "context.source", "context.model", "paths", "project", "search.candidate", "security");
        put(matrix, "context.source.git", "context.model", "context.source", "paths", "project", "search.candidate");
        put(matrix, "context.source.instruction",
                "context.source", "paths", "project", "scan.rules", "search.candidate", "security");
        put(matrix, "context.source.skill",
                "context.model", "context.source", "paths", "project", "scan.rules", "search.candidate",
                "security", "security.redaction", "token");
        put(matrix, "context",
                "context.model", "context.source", "context.source.git", "context.source.skill", "index", "paths",
                "project", "ranking", "search", "search.candidate", "security", "security.redaction", "token");
        put(matrix, "exposure",
                "context", "context.model", "context.source", "index", "paths", "project", "ranking", "search",
                "security", "security.redaction");
        // Points d'entrée.
        put(matrix, "cli",
                "application", "config", "context", "exposure", "index", "project", "ranking", "search", "security");
        SortedSet<String> everythingButCli = new TreeSet<>(matrix.keySet());
        everythingButCli.remove(CLI);
        matrix.put(APPLICATION, everythingButCli);
        return Collections.unmodifiableSortedMap(matrix);
    }

    private static void put(SortedMap<String, SortedSet<String>> matrix, String pkg, String... allowed) {
        matrix.put(ROOT + pkg, names(allowed));
    }

    private static SortedSet<String> names(String... relative) {
        SortedSet<String> names = new TreeSet<>();
        for (String name : relative) {
            names.add(ROOT + name);
        }
        return names;
    }
}
