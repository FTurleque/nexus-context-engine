package com.nexus.exposure;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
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

    /** Opérations exposées par MCP seul ; la CLI et REST n'ont pas d'équivalent. */
    public static final List<String> MCP_ONLY_OPERATIONS = List.of("find_symbol", "find_usages");

    /**
     * Commandes CLI qui construisent leur contexte sans filtre de source : la CLI n'a pas d'option de
     * sources demandées, alors que REST et MCP acceptent {@code requestedSources}. Divergence déclarée
     * (capacité {@code query-parameter-normalization}), documentée dans {@code docs/developer/cli.md}.
     */
    public static final List<String> CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES = List.of("context", "context-federated");

    private PublicOutputSchema() {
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
