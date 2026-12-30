package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Session JDT LS factice : journal ordonné des échanges et réponses préparées. L'URI de la racine y est
 * remplacée par {@value #ROOT}, pour des attentes valables sur tout poste.
 */
final class RecordingJdtSession implements JdtSession {

    static final String ROOT = "root:/";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String rootUri;
    private final Map<String, String> responses;
    private final List<String> journal;

    /** @param responses réponse par requête, sous la forme écrite au journal ; une requête absente rend {@code []} */
    RecordingJdtSession(String rootUri, Map<String, String> responses, List<String> journal) {
        this.rootUri = rootUri;
        this.responses = responses;
        this.journal = journal;
    }

    @Override
    public void initialize() {
        journal.add("initialize");
    }

    @Override
    public JsonNode request(String method, JsonNode params) throws IOException {
        String request = exchange(method, params);
        journal.add("request " + request);
        return JSON.readTree(responses.getOrDefault(request, "[]").replace(ROOT, rootUri));
    }

    @Override
    public void notify(String method, JsonNode params) {
        journal.add("notify " + exchange(method, params));
    }

    @Override
    public void close() {
        journal.add("close");
    }

    private String exchange(String method, JsonNode params) {
        return method + " " + params.toString().replace(rootUri, ROOT);
    }
}
