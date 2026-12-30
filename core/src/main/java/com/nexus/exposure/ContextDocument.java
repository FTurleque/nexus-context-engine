package com.nexus.exposure;

import com.nexus.paths.RepositoryPath;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Sortie JSON de contexte fournie par un appelant : une entrée non fiable, même produite par NEXUS.
 *
 * <p>Les bornes de structure sont vérifiées avant toute autre lecture. L'arbre désérialisé est ensuite lu
 * d'après les composantes de {@link PublicOutput.Context} ou de {@link PublicOutput.FederatedContext} : un
 * champ facultatif absent est relevé, un champ inconnu est compté, une valeur hors contrat est refusée. Un
 * refus nomme le document et le champ, jamais une valeur ni une clé fournie. Un chemin est validé, jamais
 * ouvert.</p>
 */
final class ContextDocument {

    /** Niveaux d'objets et de listes, racine comprise. */
    static final int MAX_DEPTH = 16;
    /** Valeurs du document entier : la racine, chaque objet, chaque liste et chaque scalaire. */
    static final int MAX_VALUES = 100_000;

    /** L'écart de deux nombres admis reste fini. */
    private static final double MAX_MAGNITUDE = Double.MAX_VALUE / 2;
    private static final String PROJECT = "project";
    private static final String PROJECTS = "projects";
    private static final String ITEMS = "items";
    private static final Set<String> REQUIRED = Set.of(PROJECT, PROJECTS, ITEMS, "items.type", "items.path",
            "items.project", "items.item", "project.id");
    private static final Set<String> NULLABLE = Set.of("items.symbol", "project.lastIndexedAt");

    /** Objet JSON relu : les seuls champs du contrat, triés ; les entiers y sont des {@link Long}. */
    record Node(SortedMap<String, Object> fields) {
        Node {
            fields = Collections.unmodifiableSortedMap(fields);
        }

        Object get(String field) {
            return fields.get(field);
        }

        String text(String field) {
            return (String) fields.get(field);
        }

        Integer integer(String field) {
            return fields.get(field) instanceof Long value ? Math.toIntExact(value) : null;
        }

        List<Object> list(String field) {
            return fields.get(field) instanceof List<?> values ? Collections.unmodifiableList(values) : List.of();
        }

        SortedMap<String, Object> map(String field) {
            return fields.get(field) instanceof Node(var nested) ? nested : Collections.emptySortedMap();
        }
    }

    /** Élément servi, à son rang (à partir de 1) ; {@code project} vaut {@code null} dans un contexte simple. */
    record Item(int rank, Node project, Node fields) {
    }

    private final String name;
    private final boolean federated;
    private final SortedSet<String> absentFields = new TreeSet<>();
    private final Node root;
    private int unknownFields;

    private ContextDocument(String name, Map<?, ?> json) {
        this.name = name;
        this.federated = !json.containsKey(PROJECT);
        if (federated && !json.containsKey(PROJECTS)) {
            throw invalid("project ou projects", "est obligatoire");
        }
        this.root = object(federated ? PublicOutput.FederatedContext.class : PublicOutput.Context.class, json, "");
        if (json.containsKey(PublicOutputSchema.CLI_COMMAND_FIELD)) {
            unknownFields--;
        }
    }

    /**
     * Lit un arbre JSON désérialisé ({@code Map}, {@code List}, scalaires).
     *
     * @param name nom du document dans les messages : {@code before} ou {@code after}
     * @throws IllegalArgumentException si l'arbre dépasse une borne ou n'est pas une sortie de contexte
     */
    static ContextDocument read(String name, Object tree) {
        requireBounded(name, tree, 1, 0);
        if (!(tree instanceof Map<?, ?> json)) {
            throw new IllegalArgumentException(name + " doit être un objet JSON");
        }
        return new ContextDocument(name, json);
    }

    boolean federated() {
        return federated;
    }

    Node root() {
        return root;
    }

    int unknownFields() {
        return unknownFields;
    }

    /** Champs facultatifs du contrat absents d'au moins un endroit du document. */
    SortedSet<String> absentFields() {
        return Collections.unmodifiableSortedSet(absentFields);
    }

    /** Projets du champ {@code field} ({@code projects}, {@code unservedProjects}), ou projet du contexte simple. */
    List<Node> projects(String field) {
        return federated || !PROJECTS.equals(field)
                ? root.list(field).stream().map(Node.class::cast).toList()
                : List.of((Node) root.get(PROJECT));
    }

    List<Item> items() {
        List<Item> items = new ArrayList<>();
        for (Object value : root.list(ITEMS)) {
            Node element = (Node) value;
            items.add(federated
                    ? new Item(items.size() + 1, (Node) element.get(PROJECT), (Node) element.get("item"))
                    : new Item(items.size() + 1, null, element));
        }
        return items;
    }

    private static int requireBounded(String name, Object value, int level, int counted) {
        int total = counted + 1;
        if (total > MAX_VALUES) {
            throw new IllegalArgumentException(name + " dépasse " + MAX_VALUES + " valeurs");
        }
        return switch (value) {
            case Map<?, ?> map -> requireChildrenBounded(name, map.values(), level, total);
            case List<?> list -> requireChildrenBounded(name, list, level, total);
            case null, default -> total;
        };
    }

    private static int requireChildrenBounded(String name, Collection<?> children, int level, int counted) {
        if (level > MAX_DEPTH) {
            throw new IllegalArgumentException(name + " dépasse " + MAX_DEPTH + " niveaux");
        }
        int total = counted;
        for (Object child : children) {
            total = requireBounded(name, child, level + 1, total);
        }
        return total;
    }

    private Node object(Class<?> type, Object value, String path) {
        if (!(value instanceof Map<?, ?> json)) {
            throw invalid(path, "doit être un objet");
        }
        SortedMap<String, Object> fields = new TreeMap<>();
        for (RecordComponent component : type.getRecordComponents()) {
            String field = path.isEmpty() ? component.getName() : path + "." + component.getName();
            if (json.containsKey(component.getName())) {
                // L'élément d'un contexte fédéré porte les mêmes noms de champ que celui d'un contexte simple.
                String nested = "items.item".equals(field) ? ITEMS : field;
                fields.put(component.getName(),
                        value(component.getGenericType(), json.get(component.getName()), nested));
            } else if (REQUIRED.contains(field)) {
                throw invalid(field, "est obligatoire");
            } else {
                absentFields.add(field);
            }
        }
        unknownFields += json.size() - fields.size();
        return new Node(fields);
    }

    private Object value(Type type, Object value, String field) {
        if (type instanceof ParameterizedType generic) {
            Type[] arguments = generic.getActualTypeArguments();
            return arguments.length == 1 ? list(arguments[0], value, field) : map(arguments[1], value, field);
        }
        Class<?> declared = (Class<?>) type;
        if (declared.isRecord()) {
            return object(declared, value, declared == PublicOutput.Project.class ? PROJECT : field);
        }
        return declared.isSealed() ? object(widestVariant(declared), value, field) : scalar(declared, value, field);
    }

    /** Variante « expliquée » des métadonnées : elle porte toutes les clés de l'autre. */
    private static Class<?> widestVariant(Class<?> sealed) {
        return Arrays.stream(sealed.getPermittedSubclasses())
                .max(Comparator.comparingInt(variant -> variant.getRecordComponents().length))
                .orElseThrow();
    }

    private List<Object> list(Type element, Object value, String field) {
        if (!(value instanceof List<?> json)) {
            throw invalid(field, "doit être une liste");
        }
        List<Object> values = new ArrayList<>(json.size());
        json.forEach(child -> values.add(value(element, child, field)));
        return values;
    }

    private Node map(Type element, Object value, String field) {
        if (!(value instanceof Map<?, ?> json)) {
            throw invalid(field, "doit être un objet");
        }
        SortedMap<String, Object> values = new TreeMap<>();
        json.forEach((key, child) -> values.put(String.valueOf(key), value(element, child, field)));
        return new Node(values);
    }

    private Object scalar(Class<?> declared, Object value, String field) {
        if (value == null && NULLABLE.contains(field)) {
            return null;
        }
        Object read = switch (declared.getSimpleName()) {
            case "String" -> value instanceof String ? value : null;
            case "boolean" -> value instanceof Boolean ? value : null;
            case "int", "Integer" -> integer(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
            case "long" -> integer(value, Long.MIN_VALUE, Long.MAX_VALUE);
            case "double", "Double" -> decimal(value);
            default -> throw new IllegalStateException("Type de contrat non géré : " + declared.getName());
        };
        if (read == null) {
            throw invalid(field, "n'a pas le type du contrat ou dépasse sa borne");
        }
        return "items.path".equals(field) ? repositoryPath((String) read, field) : read;
    }

    private static Long integer(Object value, long minimum, long maximum) {
        if (!(value instanceof Integer || value instanceof Long)) {
            return null;
        }
        long number = ((Number) value).longValue();
        return number >= minimum && number <= maximum ? Long.valueOf(number) : null;
    }

    /** {@code -0.0} est lu comme {@code 0.0}, un nombre entier comme le décimal égal. */
    private static Double decimal(Object value) {
        return value instanceof Number number && Math.abs(number.doubleValue()) <= MAX_MAGNITUDE
                ? Double.valueOf(number.doubleValue() + 0.0d)
                : null;
    }

    private String repositoryPath(String path, String field) {
        try {
            return RepositoryPath.fromProvider(path).value();
        } catch (IllegalArgumentException notRelative) {
            throw invalid(field, "doit être un chemin relatif au projet");
        }
    }

    private IllegalArgumentException invalid(String field, String problem) {
        return new IllegalArgumentException(name + " : " + field + " " + problem);
    }
}
