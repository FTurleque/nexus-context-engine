package com.nexus.mcp;

import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.RequestedSourcesPolicy;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Responsabilité interne de la frontière MCP. */
final class McpToolArguments {

    static final int MAX_REQUESTED_SOURCES = RequestedSourcesPolicy.MAX_REQUESTED_SOURCES;
    static final int MAX_CONSTRAINTS = 32;
    static final int MAX_CONSTRAINT_KEY_CHARS = 128;
    static final int MAX_CONSTRAINT_VALUE_CHARS = 2_048;
    static final int MAX_CONSTRAINT_TOTAL_CHARS = 16_384;

    private McpToolArguments() {
    }

    static String requiredString(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (!(value instanceof String string) || string.isBlank()) {
            throw new IllegalArgumentException(name + " est obligatoire");
        }
        return string.trim();
    }

    static int positiveInteger(
            Map<String, Object> arguments,
            String name,
            int defaultValue,
            int maximum) {
        Object value = arguments.get(name);
        if (value == null) {
            return defaultValue;
        }
        try {
            int parsed = new BigDecimal(value.toString()).toBigIntegerExact().intValueExact();
            if (parsed <= 0) {
                throw new IllegalArgumentException(name + " doit être strictement positif");
            }
            if (parsed > maximum) {
                throw new IllegalArgumentException(name + " doit être inférieur ou égal à " + maximum);
            }
            return parsed;
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalArgumentException(name + " doit être un entier dans les bornes autorisées", exception);
        }
    }

    static boolean booleanValue(Map<String, Object> arguments, String name, boolean defaultValue) {
        Object value = arguments.get(name);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        String normalized = value.toString().trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(name + " doit être un booléen true ou false");
        };
    }

    /** La conversion est celle du cœur, partagée avec REST ({@link RequestedSourcesPolicy}). */
    static Set<CandidateType> requestedSources(Object value) {
        return RequestedSourcesPolicy.parse(value);
    }

    static Map<String, String> stringMap(Object value) {
        if (value == null) {
            return Map.of();
        }
        if (!(value instanceof Map<?, ?> values)) {
            throw new IllegalArgumentException("constraints doit être un objet");
        }
        if (values.size() > MAX_CONSTRAINTS) {
            throw new IllegalArgumentException("constraints doit contenir au plus " + MAX_CONSTRAINTS + " entrées");
        }

        Map<String, String> result = new LinkedHashMap<>();
        long totalCharacters = 0L;
        for (Map.Entry<?, ?> entry : values.entrySet()) {
            if (!(entry.getKey() instanceof String rawKey) || !(entry.getValue() instanceof String rawValue)) {
                throw new IllegalArgumentException("constraints doit contenir uniquement des clés et valeurs chaîne");
            }
            String key = rawKey.trim();
            if (key.isEmpty()) {
                throw new IllegalArgumentException("constraints ne doit pas contenir de clé vide");
            }
            if (key.length() > MAX_CONSTRAINT_KEY_CHARS) {
                throw new IllegalArgumentException(
                        "clé constraints trop longue (maximum " + MAX_CONSTRAINT_KEY_CHARS + " caractères)");
            }
            if (rawValue.length() > MAX_CONSTRAINT_VALUE_CHARS) {
                throw new IllegalArgumentException(
                        "valeur constraints trop longue (maximum " + MAX_CONSTRAINT_VALUE_CHARS + " caractères)");
            }
            totalCharacters += (long) key.length() + rawValue.length();
            if (totalCharacters > MAX_CONSTRAINT_TOTAL_CHARS) {
                throw new IllegalArgumentException(
                        "constraints trop volumineux (maximum " + MAX_CONSTRAINT_TOTAL_CHARS + " caractères)");
            }
            if (result.putIfAbsent(key, rawValue) != null) {
                throw new IllegalArgumentException("constraints contient une clé dupliquée après normalisation : " + key);
            }
        }
        return Map.copyOf(result);
    }
}
