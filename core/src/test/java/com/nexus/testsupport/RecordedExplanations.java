package com.nexus.testsupport;

import com.nexus.search.candidate.SearchExplanations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Canal d'explication qui garde chaque raison reçue, dans l'ordre et sans dédoublonner. */
public final class RecordedExplanations implements SearchExplanations {

    private final List<String> results = new ArrayList<>();
    private final Map<String, List<String>> candidates = new TreeMap<>();

    @Override
    public void result(String reason) {
        results.add(reason);
    }

    @Override
    public void candidate(String candidateId, String reason) {
        candidates.computeIfAbsent(candidateId, id -> new ArrayList<>()).add(reason);
    }

    public List<String> results() {
        return results;
    }

    public Map<String, List<String>> candidates() {
        return candidates;
    }
}
