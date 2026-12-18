package com.nexus.exposure;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Typage des métadonnées de contexte (AUD-QUA-04) : remplit les records {@link PublicOutput.ContextMetadata}
 * et {@link PublicOutput.FederatedContextMetadata} depuis les métadonnées internes d'un bundle, déjà
 * filtrées par {@link PublicContextPolicy}.
 *
 * <p>Le record est la seule source des clés : chaque composante lit la clé de même nom, convertie selon
 * son type, si bien qu'une clé ajoutée ou renommée dans le record sans changement du producteur (ou
 * l'inverse) est repérée par {@code ContextMetadataContractTest}. Une clé absente d'un bundle de
 * producteur tiers prend la valeur neutre de son type ; une valeur d'un autre type que celui de la
 * composante est refusée. Les clés que le record ne déclare pas ne sortent pas.</p>
 */
final class ContextMetadataProjection {

    /** Clé des compteurs du cache de contexte Git, présente sous {@code explain} seulement. */
    static final String GIT_CONTEXT_CACHE = "gitContextCache";

    /** Valeur neutre d'une clé absente, par type de composante scalaire gérée. */
    private static final Map<Class<?>, Object> ABSENT_SCALARS = Map.of(
            int.class, 0,
            long.class, 0L,
            double.class, 0.0d,
            boolean.class, Boolean.FALSE,
            String.class, "");

    private ContextMetadataProjection() {
    }

    static PublicOutput.ContextMetadata context(Map<String, Object> metadata) {
        return metadata.containsKey(GIT_CONTEXT_CACHE)
                ? fill(PublicOutput.ExplainedContextMetadata.class, metadata)
                : fill(PublicOutput.StandardContextMetadata.class, metadata);
    }

    static PublicOutput.FederatedContextMetadata federated(Map<String, Object> metadata) {
        return metadata.containsKey(GIT_CONTEXT_CACHE)
                ? fill(PublicOutput.ExplainedFederatedContextMetadata.class, metadata)
                : fill(PublicOutput.StandardFederatedContextMetadata.class, metadata);
    }

    private static <R extends Record> R fill(Class<R> type, Map<String, Object> source) {
        RecordComponent[] components = type.getRecordComponents();
        Class<?>[] types = new Class<?>[components.length];
        Object[] values = new Object[components.length];
        for (int index = 0; index < components.length; index++) {
            types[index] = components[index].getType();
            values[index] = convert(components[index].getName(), components[index].getGenericType(),
                    source.get(components[index].getName()));
        }
        try {
            Constructor<R> constructor = type.getDeclaredConstructor(types);
            return constructor.newInstance(values);
        } catch (InvocationTargetException exception) {
            throw new IllegalStateException(
                    "Métadonnées de contexte invalides pour " + type.getSimpleName(), exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(
                    "Impossible de construire " + type.getSimpleName(), exception);
        }
    }

    private static Object convert(String key, Type type, Object value) {
        if (type instanceof Class<?> raw) {
            return raw.isRecord() ? nested(key, raw.asSubclass(Record.class), value) : scalar(key, raw, value);
        }
        if (type instanceof ParameterizedType parameterized) {
            return container(key, parameterized, value);
        }
        throw unsupported(key, type);
    }

    private static Object scalar(String key, Class<?> type, Object value) {
        if (!ABSENT_SCALARS.containsKey(type)) {
            throw unsupported(key, type);
        }
        if (value == null) {
            return ABSENT_SCALARS.get(type);
        }
        if (type == String.class) {
            return text(key, value);
        }
        if (type == boolean.class) {
            return bool(key, value);
        }
        Number number = number(key, value);
        if (type == int.class) {
            return number.intValue();
        }
        return type == long.class ? (Object) number.longValue() : (Object) number.doubleValue();
    }

    private static Object container(String key, ParameterizedType type, Object value) {
        Class<?> raw = (Class<?>) type.getRawType();
        if (List.class.isAssignableFrom(raw)) {
            return texts(key, value);
        }
        if (SortedMap.class.isAssignableFrom(raw)) {
            return map(key, type.getActualTypeArguments()[1], value);
        }
        throw unsupported(key, type);
    }

    private static IllegalStateException unsupported(String key, Type type) {
        return new IllegalStateException("Type de métadonnée de contexte non géré pour " + key + " : " + type);
    }

    /** Sous-structure à clés fixes : un record interne de compteurs, ou une map de mêmes clés. */
    private static Object nested(String key, Class<? extends Record> type, Object value) {
        Map<String, Object> source = new TreeMap<>();
        if (value instanceof Record internal) {
            for (RecordComponent component : internal.getClass().getRecordComponents()) {
                try {
                    source.put(component.getName(), component.getAccessor().invoke(internal));
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException("Métadonnée de contexte illisible : " + key, exception);
                }
            }
        } else if (value instanceof Map<?, ?> map) {
            map.forEach((name, nestedValue) -> source.put(String.valueOf(name), nestedValue));
        } else if (value != null) {
            throw unexpected(key, value);
        }
        return fill(type, source);
    }

    private static List<String> texts(String key, Object value) {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof Iterable<?> elements)) {
            throw unexpected(key, value);
        }
        List<String> texts = new ArrayList<>();
        for (Object element : elements) {
            texts.add(text(key, element));
        }
        return texts;
    }

    private static Object map(String key, Type valueType, Object value) {
        SortedMap<String, Object> converted = new TreeMap<>();
        if (value == null) {
            return converted;
        }
        if (!(value instanceof Map<?, ?> source)) {
            throw unexpected(key, value);
        }
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            String entryKey = String.valueOf(entry.getKey());
            if (valueType == Integer.class) {
                converted.put(entryKey, number(key, entry.getValue()).intValue());
            } else {
                converted.put(entryKey, texts(key, entry.getValue()));
            }
        }
        return converted;
    }

    private static Number number(String key, Object value) {
        if (value instanceof Number number) {
            return number;
        }
        throw unexpected(key, value);
    }

    private static Boolean bool(String key, Object value) {
        if (value instanceof Boolean enabled) {
            return enabled;
        }
        throw unexpected(key, value);
    }

    private static String text(String key, Object value) {
        if (value instanceof String text) {
            return text;
        }
        throw unexpected(key, value);
    }

    private static IllegalStateException unexpected(String key, Object value) {
        return new IllegalStateException("Métadonnée de contexte « " + key + " » de type inattendu : "
                + (value == null ? "null" : value.getClass().getSimpleName()));
    }
}
