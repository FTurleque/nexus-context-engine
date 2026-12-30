package com.nexus.exposure;

import com.nexus.exposure.ContextDocument.Item;
import com.nexus.exposure.ContextDocument.Node;
import com.nexus.exposure.PublicOutput.ComparedContext;
import com.nexus.exposure.PublicOutput.ComparedItem;
import com.nexus.exposure.PublicOutput.ComparedProject;
import com.nexus.exposure.PublicOutput.ContentChange;
import com.nexus.exposure.PublicOutput.ContextComparison;
import com.nexus.exposure.PublicOutput.ItemChange;
import com.nexus.exposure.PublicOutput.MetadataChange;
import com.nexus.exposure.PublicOutput.ScoreComponentChange;
import com.nexus.index.FileHasher;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Écarts entre deux sorties de contexte, sur les valeurs brutes : le résultat ne sort du cœur qu'après
 * {@link ContextComparisonProjection}. Un champ absent d'un document, ou que {@code explain} rend incomparable,
 * est nommé dans {@code notCompared} et n'est jamais un changement. Une liste se compare sans son ordre.
 */
final class ContextComparator {

    /**
     * Champs ni comparés ni nommés dans {@code notCompared} : ils varient sans que le contexte change
     * (durées, cache Git et travail de découverte qu'il évite, état d'indexation du
     * projet) ou sont déjà rendus ({@code query}, nom du projet).
     */
    static final Set<String> NEVER_COMPARED = Set.of(
            "durationMs", "metadata.gitContextCache", "metadata.nativeDiscoveryWork", "metadata.query",
            "metadata.taskMaterializationWork.elapsedMillis",
            "metadata.taskMaterializationWork.remainingDurationMillis",
            "project.name", "project.sourceType", "project.languages", "project.technologies",
            "project.lastIndexedAt", "project.indexStatus");

    /** Segments du plus long champ du contrat ({@code metadata.taskMaterializationWork.elapsedMillis}). */
    private static final int MAX_FIELD_SEGMENTS = 3;
    private static final String PROJECTS = "projects";
    private static final String UNSERVED_PROJECTS = "unservedProjects";
    private static final String METADATA = "metadata";
    private static final String EXCLUDED = "excluded";
    private static final String REASONS = "reasons";
    private static final String ITEMS_REASONS = "items." + REASONS;
    private static final String EXPLAIN = "explain";
    private static final String ESTIMATED_TOKENS = "estimatedTokens";
    private static final String SCORE = "score";

    private final ContextDocument before;
    private final ContextDocument after;
    private final SortedSet<String> notCompared = new TreeSet<>();

    private ContextComparator(ContextDocument before, ContextDocument after) {
        this.before = before;
        this.after = after;
    }

    static ContextComparison compare(ContextDocument before, ContextDocument after) {
        if (before.federated() != after.federated()) {
            throw new IllegalArgumentException(
                    "before et after doivent être deux contextes simples ou deux contextes fédérés");
        }
        return new ContextComparator(before, after).compare();
    }

    private ContextComparison compare() {
        collectNotCompared();
        List<Item> beforeItems = before.items();
        List<Item> afterItems = after.items();
        Item[] matches = ContextItemPairing.match(beforeItems, afterItems);
        Set<Integer> matchedRanks = new HashSet<>();
        List<ComparedItem> added = new ArrayList<>();
        List<ItemChange> changed = new ArrayList<>();
        int unchanged = 0;
        for (Item item : afterItems) {
            Item previous = matches[item.rank() - 1];
            if (previous == null) {
                added.add(item(item));
                continue;
            }
            matchedRanks.add(previous.rank());
            if (sameItem(previous, item)) {
                unchanged++;
            } else {
                changed.add(change(previous, item));
            }
        }
        List<ComparedItem> removed = beforeItems.stream()
                .filter(item -> !matchedRanks.contains(item.rank())).map(ContextComparator::item).toList();
        List<ComparedProject> addedProjects = minusProjects(after, before);
        List<ComparedProject> removedProjects = minusProjects(before, after);
        List<String> addedExclusions = minus(after.root(), before.root(), EXCLUDED, EXCLUDED);
        List<String> removedExclusions = minus(before.root(), after.root(), EXCLUDED, EXCLUDED);
        List<MetadataChange> metadata = metadata();
        boolean difference = !sameRequest()
                || !List.of(added, removed, changed, addedProjects, removedProjects, addedExclusions,
                        removedExclusions, metadata).stream().allMatch(List::isEmpty);
        return new ContextComparison(before.federated() ? "context-federated" : "context", difference,
                context(before, beforeItems.size()), context(after, afterItems.size()),
                addedProjects, removedProjects, unchanged, added, removed, changed,
                addedExclusions, removedExclusions, metadata, List.copyOf(notCompared));
    }

    private void collectNotCompared() {
        notCompared.addAll(before.absentFields());
        notCompared.addAll(after.absentFields());
        notCompared.removeIf(field -> matches(NEVER_COMPARED, field));
        Object beforeExplain = before.root().get(EXPLAIN);
        Object afterExplain = after.root().get(EXPLAIN);
        if (!Boolean.TRUE.equals(beforeExplain) || !Boolean.TRUE.equals(afterExplain)) {
            notCompared.add(ITEMS_REASONS);
            notCompared.add(EXCLUDED);
        }
        // Sans explain, la liste des exclusions est vidée et ce compteur vaut zéro.
        if (!before.federated() && !notCompared.contains(METADATA)
                && (beforeExplain == null || !beforeExplain.equals(afterExplain))) {
            notCompared.add("metadata.excludedItems");
        }
    }

    /** Vrai si {@code field}, ou l'un des champs du contrat qui le contiennent, est dans {@code fields}. */
    private static boolean matches(Set<String> fields, String field) {
        int end = -1;
        for (int segment = 0; segment < MAX_FIELD_SEGMENTS; segment++) {
            end = field.indexOf('.', end + 1);
            if (fields.contains(end < 0 ? field : field.substring(0, end))) {
                return true;
            }
            if (end < 0) {
                return false;
            }
        }
        return false;
    }

    private boolean sameRequest() {
        for (String field : List.of("query", EXPLAIN, "tokenBudget", ESTIMATED_TOKENS)) {
            if (!notCompared.contains(field) && !Objects.equals(before.root().get(field), after.root().get(field))) {
                return false;
            }
        }
        return notCompared.contains(UNSERVED_PROJECTS)
                || projectIds(before, UNSERVED_PROJECTS).equals(projectIds(after, UNSERVED_PROJECTS));
    }

    private boolean sameItem(Item previous, Item current) {
        if (previous.rank() != current.rank()) {
            return false;
        }
        for (String field : PublicOutputSchema.keys(PublicOutput.ContextItem.class)) {
            boolean same = REASONS.equals(field)
                    ? minus(previous.fields(), current.fields(), REASONS, ITEMS_REASONS).isEmpty()
                            && minus(current.fields(), previous.fields(), REASONS, ITEMS_REASONS).isEmpty()
                    : notCompared.contains("items." + field)
                            || Objects.equals(previous.fields().get(field), current.fields().get(field));
            if (!same) {
                return false;
            }
        }
        return true;
    }

    private ItemChange change(Item previous, Item current) {
        return new ItemChange(item(previous), item(current),
                notCompared.contains("items.score") ? null
                        : delta((Double) previous.fields().get(SCORE), (Double) current.fields().get(SCORE)),
                scoreComponents(previous.fields(), current.fields()),
                minus(current.fields(), previous.fields(), REASONS, ITEMS_REASONS),
                minus(previous.fields(), current.fields(), REASONS, ITEMS_REASONS),
                content(previous.fields().text("content"), current.fields().text("content")));
    }

    private List<ScoreComponentChange> scoreComponents(Node previous, Node current) {
        if (notCompared.contains("items.scoreComponents")) {
            return List.of();
        }
        SortedMap<String, Object> left = previous.map("scoreComponents");
        SortedMap<String, Object> right = current.map("scoreComponents");
        SortedSet<String> components = new TreeSet<>(left.keySet());
        components.addAll(right.keySet());
        List<ScoreComponentChange> changes = new ArrayList<>();
        for (String component : components) {
            Double old = (Double) left.get(component);
            Double now = (Double) right.get(component);
            if (!Objects.equals(old, now)) {
                changes.add(new ScoreComponentChange(component, old, now, delta(old, now)));
            }
        }
        return changes;
    }

    private static Double delta(Double previous, Double current) {
        return previous == null || current == null ? null : Double.valueOf(current - previous);
    }

    private ContentChange content(String previous, String current) {
        return notCompared.contains("items.content") || previous.equals(current) ? null
                : new ContentChange(sha256(previous), sha256(current));
    }

    private static String sha256(String content) {
        return FileHasher.sha256(content.getBytes(StandardCharsets.UTF_8));
    }

    private List<MetadataChange> metadata() {
        SortedMap<String, Object> left = new TreeMap<>();
        SortedMap<String, Object> right = new TreeMap<>();
        flatten("", before.root().get(METADATA), left);
        flatten("", after.root().get(METADATA), right);
        SortedSet<String> keys = new TreeSet<>(left.keySet());
        keys.addAll(right.keySet());
        List<MetadataChange> changes = new ArrayList<>();
        for (String key : keys) {
            String field = METADATA + "." + key;
            Object old = left.get(key);
            Object now = right.get(key);
            if (matches(NEVER_COMPARED, field) || matches(notCompared, field) || Objects.equals(old, now)) {
                continue;
            }
            if (old instanceof List<?> || now instanceof List<?>) {
                List<String> added = minus(elements(now), elements(old));
                List<String> removed = minus(elements(old), elements(now));
                if (!added.isEmpty() || !removed.isEmpty()) {
                    changes.add(new MetadataChange(key, null, null, added, removed));
                }
            } else {
                changes.add(new MetadataChange(key, Objects.toString(old, null), Objects.toString(now, null),
                        List.of(), List.of()));
            }
        }
        return changes;
    }

    /** Une clé imbriquée, ou d'un tableau par projet, s'écrit avec un point. */
    private static void flatten(String key, Object value, SortedMap<String, Object> leaves) {
        if (value instanceof Node(var fields)) {
            fields.forEach((name, child) -> flatten(key.isEmpty() ? name : key + "." + name, child, leaves));
        } else if (value != null) {
            leaves.put(key, value);
        }
    }

    private static List<?> elements(Object value) {
        return value instanceof List<?> values ? values : List.of();
    }

    private List<String> minus(Node from, Node other, String field, String contractField) {
        return notCompared.contains(contractField) ? List.of() : minus(from.list(field), other.list(field));
    }

    /** Valeurs de {@code from} en trop par rapport à {@code other}, répétitions comptées, dans leur ordre. */
    private static List<String> minus(List<?> from, List<?> other) {
        Map<Object, Integer> remaining = new HashMap<>();
        other.forEach(value -> remaining.merge(value, 1, Integer::sum));
        return from.stream().filter(value -> remaining.merge(value, -1, Integer::sum) < 0)
                .map(String::valueOf).toList();
    }

    private static List<ComparedProject> minusProjects(ContextDocument from, ContextDocument other) {
        Set<String> seen = new HashSet<>(projectIds(other, PROJECTS));
        return from.projects(PROJECTS).stream().filter(project -> seen.add(project.text("id")))
                .map(ContextComparator::project).toList();
    }

    private static Set<String> projectIds(ContextDocument document, String field) {
        Set<String> ids = new HashSet<>();
        document.projects(field).forEach(project -> ids.add(project.text("id")));
        return ids;
    }

    private static ComparedProject project(Node project) {
        return project == null ? null : new ComparedProject(project.text("id"), project.text("name"));
    }

    private static ComparedContext context(ContextDocument document, int items) {
        Node root = document.root();
        return new ComparedContext(root.text("query"), (Boolean) root.get(EXPLAIN), root.integer("tokenBudget"),
                root.integer(ESTIMATED_TOKENS), items, document.unknownFields(),
                document.projects(UNSERVED_PROJECTS).stream().map(ContextComparator::project).toList());
    }

    private static ComparedItem item(Item item) {
        Node fields = item.fields();
        return new ComparedItem(project(item.project()), item.rank(), fields.text("type"), fields.text("path"),
                fields.text("symbol"), fields.integer("startLine"), fields.integer("endLine"),
                (Double) fields.get(SCORE), fields.integer(ESTIMATED_TOKENS), (Boolean) fields.get("truncated"),
                fields.text("origin"), fields.text("trust"));
    }
}
