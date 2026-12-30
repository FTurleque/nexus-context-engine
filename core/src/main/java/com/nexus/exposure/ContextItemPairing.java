package com.nexus.exposure;

import com.nexus.exposure.ContextDocument.Item;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Appariement des éléments de deux contextes, dans le même projet et le même chemin. Quatre étapes, chacune sur
 * tous les éléments restants avant la suivante : même type, symbole et plage ; même symbole ; même contenu ;
 * plages qui se chevauchent. À égalité, la ligne de début, la ligne de fin puis le rang départagent.
 *
 * <p>Aucune étape ne compare toutes les paires : le coût reste celui du tri, même quand tous les éléments ont
 * le même chemin.</p>
 */
final class ContextItemPairing {

    private static final Comparator<Item> LINE_ORDER = Comparator
            .comparing((Item item) -> item.fields().integer("startLine"), Comparator.nullsLast(Integer::compare))
            .thenComparing(item -> item.fields().integer("endLine"), Comparator.nullsLast(Integer::compare))
            .thenComparingInt(Item::rank);

    private final List<Item> before;
    private final List<Item> after;
    private final Item[] matches;

    private ContextItemPairing(List<Item> before, List<Item> after) {
        this.before = new ArrayList<>(before);
        this.after = new ArrayList<>(after);
        this.before.sort(LINE_ORDER);
        this.after.sort(LINE_ORDER);
        this.matches = new Item[after.size()];
    }

    /** Élément de {@code before} apparié à chaque élément de {@code after}, dans l'ordre de celui-ci ; {@code null} sinon. */
    static Item[] match(List<Item> before, List<Item> after) {
        ContextItemPairing pairing = new ContextItemPairing(before, after);
        pairing.pairEqual(item -> key(item, "type", "symbol", "startLine", "endLine"));
        pairing.pairEqual(item -> item.fields().get("symbol") instanceof String symbol && !symbol.isEmpty()
                ? key(item, "symbol") : null);
        pairing.pairEqual(item -> item.fields().get("content") == null ? null : key(item, "content"));
        pairing.pairOverlapping();
        return pairing.matches;
    }

    /** Projet, chemin et champs donnés ; chaque longueur est écrite, donc deux clés égales ont des champs égaux. */
    private static String key(Item item, String... fields) {
        StringBuilder key = new StringBuilder();
        append(key, item.project() == null ? null : item.project().get("id"));
        append(key, item.fields().get("path"));
        for (String field : fields) {
            append(key, item.fields().get(field));
        }
        return key.toString();
    }

    private static void append(StringBuilder key, Object value) {
        if (value == null) {
            key.append('-');
        } else {
            String text = value.toString();
            key.append(text.length()).append(':').append(text);
        }
    }

    private void pairEqual(Function<Item, String> keyOf) {
        Map<String, Deque<Item>> candidates = new HashMap<>();
        for (Item item : after) {
            String key = keyOf.apply(item);
            if (key != null) {
                candidates.computeIfAbsent(key, ignored -> new ArrayDeque<>()).add(item);
            }
        }
        before.removeIf(item -> {
            String key = keyOf.apply(item);
            Item candidate = key == null || !candidates.containsKey(key) ? null : candidates.get(key).poll();
            if (candidate != null) {
                matches[candidate.rank() - 1] = item;
            }
            return candidate != null;
        });
        after.removeIf(item -> matches[item.rank() - 1] != null);
    }

    private void pairOverlapping() {
        Map<String, List<Item>> candidates = byPath(after);
        byPath(before).forEach((path, items) -> pairOverlapping(items, candidates.getOrDefault(path, List.of())));
    }

    /** Éléments restants qui portent une plage, par projet et chemin, dans l'ordre des lignes. */
    private static Map<String, List<Item>> byPath(List<Item> items) {
        Map<String, List<Item>> groups = new HashMap<>();
        for (Item item : items) {
            if (item.fields().get("startLine") != null && item.fields().get("endLine") != null) {
                groups.computeIfAbsent(key(item), ignored -> new ArrayList<>()).add(item);
            }
        }
        return groups;
    }

    /** Deux curseurs : la plage qui finit avant le début de l'autre ne peut en chevaucher aucune suivante. */
    private void pairOverlapping(List<Item> left, List<Item> right) {
        int leftIndex = 0;
        int rightIndex = 0;
        while (leftIndex < left.size() && rightIndex < right.size()) {
            Item first = left.get(leftIndex);
            Item second = right.get(rightIndex);
            if (first.fields().integer("endLine") < second.fields().integer("startLine")) {
                leftIndex++;
            } else if (second.fields().integer("endLine") < first.fields().integer("startLine")) {
                rightIndex++;
            } else {
                matches[second.rank() - 1] = first;
                leftIndex++;
                rightIndex++;
            }
        }
    }
}
