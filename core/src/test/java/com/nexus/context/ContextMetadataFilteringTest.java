package com.nexus.context;

import com.nexus.security.PublicDiagnosticPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.RecordComponent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Filtrage des métadonnées : chaque texte des deux records reçoit la racine du projet et aucun ne la rend. Les
 * textes sont trouvés par le parcours des composantes : un texte ajouté sans filtre, une composante nulle,
 * vide ou d'un type inconnu font échouer ce test.
 */
class ContextMetadataFilteringTest {

    @TempDir
    Path root;

    @Test
    void everyTextOfASimpleContextIsFilteredExceptTheClientQuery() throws Exception {
        String query = "cherche " + root.resolve("client");
        ContextMetadata metadata = ContextMetadataFixtures.withEveryText(query, root.resolve("interne").toString());
        assertEveryTextCarriesTheRoot(metadata);

        ContextMetadata filtered = metadata.filtered(new PublicDiagnosticPolicy(List.of(root)), query);

        assertEquals(query, filtered.query());
        List<String> texts = texts(filtered);
        assertEquals(texts(metadata).size(), texts.size());
        assertEquals(Set.of(query, "./interne"), new HashSet<>(texts));
    }

    @Test
    void everyTextOfAFederatedContextIsFiltered() throws Exception {
        FederatedContextMetadata metadata =
                ContextMetadataFixtures.federatedWithEveryText(root.resolve("interne").toString());
        assertEveryTextCarriesTheRoot(metadata);

        FederatedContextMetadata filtered = metadata.filtered(new PublicDiagnosticPolicy(List.of(root)));

        List<String> texts = texts(filtered);
        assertEquals(texts(metadata).size(), texts.size());
        assertEquals(Set.of("./interne"), new HashSet<>(texts));
    }

    private void assertEveryTextCarriesTheRoot(Record metadata) throws Exception {
        List<String> texts = texts(metadata);
        assertFalse(texts.isEmpty());
        assertEquals(List.of(), texts.stream().filter(text -> !text.contains(root.toString())).toList());
    }

    private static List<String> texts(Object value) throws Exception {
        List<String> texts = new ArrayList<>();
        collect(value, texts);
        return texts;
    }

    private static void collect(Object value, List<String> texts) throws Exception {
        switch (value) {
            case String text -> texts.add(text);
            case Collection<?> list -> {
                for (Object element : list) {
                    collect(element, texts);
                }
            }
            case Map<?, ?> map -> {
                collect(map.keySet(), texts);
                collect(map.values(), texts);
            }
            case Record item -> {
                for (RecordComponent component : item.getClass().getRecordComponents()) {
                    Object nested = component.getAccessor().invoke(item);
                    if (nested == null || nested instanceof Collection<?> list && list.isEmpty()
                            || nested instanceof Map<?, ?> map && map.isEmpty()) {
                        throw new AssertionError("Composante nulle ou vide, donc non contrôlée : " + component);
                    }
                    collect(nested, texts);
                }
            }
            case Number number -> { /* aucun texte */ }
            case Boolean flag -> { /* aucun texte */ }
            default -> throw new AssertionError("Type sans règle de filtrage : " + value.getClass());
        }
    }
}
