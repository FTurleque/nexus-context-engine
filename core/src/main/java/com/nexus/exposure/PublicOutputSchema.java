package com.nexus.exposure;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Contrat de clés des sorties publiques et divergences déclarées entre canaux.
 *
 * <p>Les clés attendues sont les composantes des records de {@link PublicOutput}, dans leur ordre.
 * Les tests de parité de la CLI, de REST et de MCP comparent leur JSON réel à ce contrat : toute clé
 * ajoutée, retirée, renommée ou déplacée par un adaptateur est signalée. Le contrôle descend dans les
 * records imbriqués, les listes de records et les métadonnées de contexte (types scellés dont les
 * variantes sont des records).</p>
 */
public final class PublicOutputSchema {

    /** Clé que la CLI ajoute en tête de chaque objet JSON de premier niveau. */
    public static final String CLI_COMMAND_FIELD = "command";

    /** Canal public d'une opération. */
    public enum Channel { CLI, REST, MCP }

    /**
     * Opération publique et ses noms sur chaque canal : commandes CLI, méthodes et chemins REST, outils MCP.
     * Une liste vide signifie que le canal ne l'expose pas. {@code name} est le nom CLI de l'opération, ou
     * celui du seul canal qui l'expose.
     */
    public record Operation(String name, List<String> cli, List<String> rest, List<String> mcp) {
        public Operation {
            cli = List.copyOf(cli);
            rest = List.copyOf(rest);
            mcp = List.copyOf(mcp);
        }

        public List<String> names(Channel channel) {
            return switch (channel) {
                case CLI -> cli;
                case REST -> rest;
                case MCP -> mcp;
            };
        }
    }

    private static final String POST = "POST ";
    private static final String PROJECTS = "/api/v1/projects";
    private static final String PROJECT = PROJECTS + "/{projectId}";

    /** Toutes les opérations publiques. Un ajout sur un canal s'inscrit ici, sinon les tests de parité échouent. */
    public static final List<Operation> OPERATIONS = List.of(
            operation("project add", List.of(POST + PROJECTS), List.of()),
            operation("project list", List.of("GET " + PROJECTS, "GET " + PROJECT), List.of("list_projects")),
            operation("project remove", List.of("DELETE " + PROJECT), List.of()),
            operation("index", List.of(POST + PROJECT + "/index"), List.of("index_project")),
            operation("inspect", List.of("GET " + PROJECT + "/index"), List.of("inspect_index")),
            operation("freshness", List.of("GET " + PROJECT + "/freshness"), List.of("check_index_freshness")),
            operation("minos-import", List.of(), List.of()),
            operation("symbols", List.of(POST + PROJECT + "/symbols"), List.of("find_symbol")),
            operation("usages", List.of(POST + PROJECT + "/usages"), List.of("find_usages")),
            operation("search", List.of(POST + PROJECT + "/search", POST + PROJECT + "/explain/search"),
                    List.of("search_code")),
            operation("search-federated", List.of(POST + "/api/v1/federated/search"),
                    List.of("search_across_projects")),
            operation("context", List.of(POST + PROJECT + "/context", POST + PROJECT + "/explain/context"),
                    List.of("build_context", "explain_context")),
            operation("context-federated", List.of(POST + "/api/v1/federated/context"),
                    List.of("build_context_across_projects", "explain_context_across_projects")),
            operation("context-compare", List.of(POST + "/api/v1/context/compare"), List.of("compare_contexts")));

    /** Opérations exposées par MCP seul : aucune, un outil MCP a toujours un équivalent CLI et REST. */
    public static final List<String> MCP_ONLY_OPERATIONS = List.of();

    /**
     * Opérations exposées par la CLI et REST, absentes de MCP : un assistant ne peut ni ajouter ni retirer
     * un projet du registre, ces deux gestes restent à l'utilisateur.
     */
    public static final List<String> OPERATIONS_ABSENT_FROM_MCP = List.of("project add", "project remove");

    /** Opérations exposées par la CLI seule : l'import MINOS lit son export sur l'entrée standard. */
    public static final List<String> CLI_ONLY_OPERATIONS = List.of("minos-import");

    /**
     * Commandes CLI qui construisent leur contexte sans filtre de source : la CLI n'a pas d'option de
     * sources demandées, alors que REST et MCP acceptent {@code requestedSources}. Divergence déclarée
     * (capacité {@code query-parameter-normalization}), documentée dans {@code docs/developer/cli.md}.
     */
    public static final List<String> CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES = List.of("context", "context-federated");

    private PublicOutputSchema() {
    }

    private static Operation operation(String cli, List<String> rest, List<String> mcp) {
        return new Operation(cli, List.of(cli), rest, mcp);
    }

    /**
     * Compare les noms d'opérations réellement exposés par un canal à {@link #OPERATIONS}.
     *
     * @return une ligne par écart, qui nomme l'opération ; vide si le canal respecte la déclaration
     */
    public static List<String> undeclaredOperations(Channel channel, Collection<String> exposed) {
        List<String> declared = OPERATIONS.stream().flatMap(operation -> operation.names(channel).stream()).toList();
        List<String> differences = new ArrayList<>();
        exposed.stream().filter(name -> !declared.contains(name)).sorted()
                .forEach(name -> differences.add(name + " : exposée par " + channel + " sans être déclarée"));
        declared.stream().filter(name -> !exposed.contains(name)).sorted()
                .forEach(name -> differences.add(name + " : déclarée pour " + channel + " mais absente"));
        return differences;
    }

    /**
     * Opérations de {@code operations} absentes d'au moins un canal sans figurer dans la liste de divergences
     * qui correspond exactement à cette absence.
     *
     * @return une ligne par divergence non déclarée, qui nomme l'opération
     */
    public static List<String> undeclaredDivergences(List<Operation> operations) {
        List<String> undeclared = new ArrayList<>();
        for (Operation operation : operations) {
            List<Channel> missing = Arrays.stream(Channel.values())
                    .filter(channel -> operation.names(channel).isEmpty()).toList();
            if (!missing.isEmpty() && !declaredFor(missing).contains(operation.name())) {
                undeclared.add(operation.name() + " : absente de " + missing + " sans divergence déclarée");
            }
        }
        return undeclared;
    }

    private static List<String> declaredFor(List<Channel> missing) {
        if (missing.equals(List.of(Channel.MCP))) {
            return OPERATIONS_ABSENT_FROM_MCP;
        }
        if (missing.equals(List.of(Channel.REST, Channel.MCP))) {
            return CLI_ONLY_OPERATIONS;
        }
        return missing.equals(List.of(Channel.CLI, Channel.REST)) ? MCP_ONLY_OPERATIONS : List.of();
    }

    /** Clés attendues pour un record de {@link PublicOutput}, dans l'ordre de sérialisation. */
    public static List<String> keys(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList();
    }

    /**
     * Compare un arbre JSON désérialisé ({@code Map}, {@code List}, scalaires) au contrat du record
     * {@code type}. Les clés de {@code topLevelExtras} sont admises en tête de l'objet racine seulement.
     *
     * @return les écarts trouvés, vide si le JSON respecte le contrat
     */
    public static List<String> divergences(Class<? extends Record> type, Object json, List<String> topLevelExtras) {
        List<String> divergences = new ArrayList<>();
        if (!(json instanceof Map<?, ?> map)) {
            divergences.add("$ : objet attendu pour " + type.getSimpleName());
            return divergences;
        }
        List<String> actual = map.keySet().stream().map(String::valueOf).toList();
        int extras = 0;
        while (extras < topLevelExtras.size() && extras < actual.size()
                && actual.get(extras).equals(topLevelExtras.get(extras))) {
            extras++;
        }
        walk(type, map, actual.subList(extras, actual.size()), "$", divergences);
        return divergences;
    }

    private static void walk(Class<?> type, Map<?, ?> json, List<String> actualKeys, String path, List<String> out) {
        List<String> expected = Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList();
        if (!expected.equals(actualKeys)) {
            out.add(path + " : clés " + actualKeys + " au lieu de " + expected);
        }
        for (RecordComponent component : type.getRecordComponents()) {
            walkComponent(component, json.get(component.getName()), path + "." + component.getName(), out);
        }
    }

    private static void walkComponent(RecordComponent component, Object value, String path, List<String> out) {
        if (value instanceof Map<?, ?> nested) {
            Optional<Class<?>> described = recordOf(component.getType(), nested);
            if (described.isPresent()) {
                walk(described.get(), nested, keysOf(nested), path, out);
            }
        } else if (value instanceof List<?> list && List.class.isAssignableFrom(component.getType())) {
            walkElements(component, list, path, out);
        }
    }

    private static void walkElements(RecordComponent component, List<?> list, String path, List<String> out) {
        Class<?> element = elementType(component.getGenericType());
        if (element == null || !element.isRecord()) {
            return;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> nested) {
                walk(element, nested, keysOf(nested), path + "[]", out);
            } else {
                out.add(path + "[] : objet attendu");
            }
        }
    }

    /** Record décrivant un objet JSON : le type du composant, ou la variante d'un type scellé de records. */
    private static Optional<Class<?>> recordOf(Class<?> declared, Map<?, ?> json) {
        return declared.isRecord() ? Optional.of(declared) : variantOf(declared, keysOf(json));
    }

    /**
     * Variante d'un type scellé dont les variantes sont des records (métadonnées de contexte, avec ou sans
     * {@code explain}) : celle dont les clés sont exactement celles du JSON, à défaut celle qui en partage
     * le plus ; vide pour un type non scellé.
     */
    private static Optional<Class<?>> variantOf(Class<?> sealed, List<String> actualKeys) {
        Class<?>[] variants = sealed.getPermittedSubclasses();
        if (variants == null) {
            return Optional.empty();
        }
        return Arrays.stream(variants)
                .filter(Class::isRecord)
                .max(Comparator.comparingLong(variant -> sharedKeys(variant, actualKeys)));
    }

    /** Clés communes au record et au JSON ; l'égalité exacte des listes l'emporte sur tout recouvrement. */
    private static long sharedKeys(Class<?> variant, List<String> actualKeys) {
        List<String> keys = Arrays.stream(variant.getRecordComponents()).map(RecordComponent::getName).toList();
        return keys.equals(actualKeys) ? Long.MAX_VALUE : keys.stream().filter(actualKeys::contains).count();
    }

    private static List<String> keysOf(Map<?, ?> map) {
        return map.keySet().stream().map(String::valueOf).toList();
    }

    private static Class<?> elementType(Type generic) {
        if (generic instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments()[0] instanceof Class<?> element) {
            return element;
        }
        return null;
    }
}
