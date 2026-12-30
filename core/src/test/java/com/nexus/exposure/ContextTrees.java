package com.nexus.exposure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Sorties de contexte désérialisées et modifiables, à partir des références de {@code ContextMetadataReferenceTest}. */
public final class ContextTrees {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ContextTrees() {
    }

    /** Contexte simple expliqué, avec les éléments donnés. */
    @SafeVarargs
    public static Map<String, Object> context(Map<String, Object>... items) {
        Map<String, Object> tree = reference("context-with-git-cache.json");
        tree.put("items", new ArrayList<>(List.of(items)));
        return tree;
    }

    /** Contexte fédéré expliqué ; chaque élément vient de {@link #federatedItem}. */
    @SafeVarargs
    public static Map<String, Object> federated(Map<String, Object>... items) {
        Map<String, Object> tree = reference("federated-context-with-git-cache.json");
        tree.put("items", new ArrayList<>(List.of(items)));
        return tree;
    }

    public static Map<String, Object> federatedItem(String projectId, Map<String, Object> item) {
        Map<String, Object> project = map(reference("context.json").get("project"));
        project.put("id", projectId);
        project.put("name", "projet-" + projectId);
        Map<String, Object> element = new LinkedHashMap<>();
        element.put("project", project);
        element.put("item", item);
        return element;
    }

    public static Map<String, Object> item(String path, String symbol, int startLine, int endLine, String content) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", symbol == null ? "FILE" : "SYMBOL");
        item.put("path", path);
        item.put("symbol", symbol);
        item.put("startLine", startLine);
        item.put("endLine", endLine);
        item.put("content", content);
        item.put("score", 0.5d);
        item.put("scoreComponents", new LinkedHashMap<>(Map.of("graph", 0.2d, "text", 0.3d)));
        item.put("reasons", new ArrayList<>(List.of("raison commune")));
        item.put("estimatedTokens", 12);
        item.put("truncated", false);
        item.put("origin", "repository");
        item.put("trust", "untrusted");
        return item;
    }

    @SafeVarargs
    public static Map<String, Object> with(Map<String, Object> tree, Consumer<Map<String, Object>>... changes) {
        for (Consumer<Map<String, Object>> change : changes) {
            change.accept(tree);
        }
        return tree;
    }

    public static Map<String, Object> metadata(Map<String, Object> tree) {
        return nested(tree, "metadata");
    }

    /** Objet imbriqué, remplacé sur place par une copie modifiable typée. */
    public static Map<String, Object> nested(Map<String, Object> tree, String field) {
        Map<String, Object> copy = map(tree.get(field));
        tree.put(field, copy);
        return copy;
    }

    public static Map<String, Object> map(Object value) {
        return JSON.convertValue(value, new TypeReference<LinkedHashMap<String, Object>>() { });
    }

    public static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static Map<String, Object> reference(String name) {
        try (InputStream input = ContextTrees.class.getResourceAsStream("/exposure/" + name)) {
            return JSON.readValue(input, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
