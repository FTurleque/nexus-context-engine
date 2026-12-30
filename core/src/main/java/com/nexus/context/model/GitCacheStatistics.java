package com.nexus.context.model;

/** Compteurs du cache de contexte Git d'un runtime longue durée (BE-0070), exposés sous {@code explain}. */
public record GitCacheStatistics(int capacity, int entries, int evictions, int hits, int misses) {
}
