package com.nexus.exposure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.RecordComponent;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.nexus.exposure.ContextTrees.context;
import static com.nexus.exposure.ContextTrees.federated;
import static com.nexus.exposure.ContextTrees.federatedItem;
import static com.nexus.exposure.ContextTrees.item;
import static com.nexus.exposure.ContextTrees.metadata;
import static com.nexus.exposure.ContextTrees.nested;
import static com.nexus.exposure.ContextTrees.reference;
import static com.nexus.exposure.ContextTrees.with;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lecture d'un document fourni par l'appelant : bornes, refus sans valeur recopiée, champs absents et inconnus. */
class ContextDocumentTest {

    private static final String OUTSIDE_CONTRACT = "n'a pas le type du contrat ou dépasse sa borne";

    @ParameterizedTest
    @ValueSource(strings = {
            "context.json", "context-with-git-cache.json",
            "federated-context.json", "federated-context-with-git-cache.json"})
    void aRealOutputIsReadWithoutUnknownFieldNorAbsentFieldOutsideTheGitCache(String name) {
        Map<String, Object> tree = reference(name);
        tree.put("command", "context");

        ContextDocument document = ContextDocument.read("before", tree);

        assertEquals(name.startsWith("federated"), document.federated());
        assertEquals(0, document.unknownFields());
        assertEquals(name.contains("git-cache") ? Set.of() : Set.of("metadata.gitContextCache"),
                document.absentFields());
    }

    @Test
    void aSearchOutputIsRefusedBecauseItHasNoItems() {
        Map<String, Object> search = new HashMap<>(Map.of("project", reference("context.json").get("project"),
                "query", "FAKE1", "limit", 10, "explain", true, "durationMs", 1, "results", List.of()));

        assertEquals("after : items est obligatoire", refusal("after", search));
    }

    @Test
    void aDocumentWithoutARequiredFieldIsRefusedByName() {
        assertEquals("before doit être un objet JSON", refusal("before", List.of()));
        assertEquals("before doit être un objet JSON", refusal("before", null));
        assertEquals("before : project ou projects est obligatoire", refused(tree -> tree.remove("project")));
        assertEquals("before : project.id est obligatoire", refused(tree -> nested(tree, "project").remove("id")));
        assertEquals("before : items est obligatoire", refused(tree -> tree.remove("items")));
        assertEquals("before : items.type est obligatoire", refusedItem(item -> item.remove("type")));
        assertEquals("before : items.path est obligatoire", refusedItem(item -> item.remove("path")));
        assertEquals("before : items.item est obligatoire",
                refusal("before", federated(with(federatedItem("a", item("a", null, 1, 2, "")), e -> e.remove("item")))));
        assertEquals("before : items.project est obligatoire",
                refusal("before", federated(with(federatedItem("a", item("a", null, 1, 2, "")), e -> e.remove("project")))));
    }

    @Test
    void aValueOutsideTheContractIsRefusedWithoutBeingRepeated() {
        assertEquals("before : items.score " + OUTSIDE_CONTRACT, refusedItem(item -> item.put("score", "FAKE1")));
        assertEquals("before : items.scoreComponents " + OUTSIDE_CONTRACT,
                refusedItem(item -> item.put("scoreComponents", Map.of("FAKE1", "x"))));
        assertEquals("before : items.reasons doit être une liste", refusedItem(item -> item.put("reasons", "FAKE1")));
        assertEquals("before : items.reasons " + OUTSIDE_CONTRACT,
                refusedItem(item -> item.put("reasons", List.of(1))));
        assertEquals("before : items.scoreComponents doit être un objet",
                refusedItem(item -> item.put("scoreComponents", List.of())));
        assertEquals("before : items.type " + OUTSIDE_CONTRACT, refusedItem(item -> item.put("type", null)));
        assertEquals("before : items.truncated " + OUTSIDE_CONTRACT, refusedItem(item -> item.put("truncated", 0)));
        assertEquals("before : items doit être un objet",
                refusal("before", with(context(), tree -> tree.put("items", List.of("FAKE1")))));
        assertEquals("before : metadata.nativeDiscoveryWork doit être un objet",
                refused(tree -> metadata(tree).put("nativeDiscoveryWork", 1)));
    }

    @Test
    void aNumberIsAcceptedAtItsBoundAndRefusedBeyond() {
        ContextDocument.read("before", context(with(item("a", null, 1, 2, ""),
                item -> item.put("endLine", Integer.MAX_VALUE), item -> item.put("score", Double.MAX_VALUE / 2))));

        for (Object beyond : List.of(Integer.MAX_VALUE + 1L, BigInteger.ONE.shiftLeft(80), 1.5d)) {
            assertEquals("before : items.endLine " + OUTSIDE_CONTRACT,
                    refusedItem(item -> item.put("endLine", beyond)));
        }
        for (Object beyond : List.of(Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NaN,
                BigInteger.TEN.pow(400))) {
            assertEquals("before : items.score " + OUTSIDE_CONTRACT, refusedItem(item -> item.put("score", beyond)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/home/user/App.java", "C:\\Users\\bob\\App.java", "C:/Users/App.java",
            "\\\\serveur\\partage\\App.java", "../App.java", "src/../../App.java", "src//App.java", ""})
    void aPathThatIsNotRelativeIsRefusedWithoutBeingRepeated(String path) {
        assertEquals("before : items.path doit être un chemin relatif au projet",
                refusedItem(item -> item.put("path", path)));
    }

    @Test
    void theNumberOfValuesIsAcceptedAtTheBoundAndRefusedBeyond() {
        assertEquals(0, PublicOutputProjection.contextComparison(
                withValues(ContextDocument.MAX_VALUES), withValues(ContextDocument.MAX_VALUES)).unchangedItems());

        assertEquals("before dépasse 100000 valeurs", refusal("before", withValues(ContextDocument.MAX_VALUES + 1)));
    }

    @Test
    void sixteenLevelsUnderAnUnknownFieldAreAcceptedAndSeventeenRefused() {
        assertEquals(1, ContextDocument.read("before", withDepth(16)).unknownFields());

        assertEquals("before dépasse 16 niveaux", refusal("before", withDepth(17)));
    }

    /** Un champ ajouté à un record est relevé dès qu'il manque, sans liste à tenir. */
    @Test
    void everyOptionalFieldOfTheContractIsNamedWhenItIsAbsent() {
        for (String field : PublicOutputSchema.keys(PublicOutput.Context.class)) {
            if (!Set.of("project", "items").contains(field)) {
                assertEquals(Set.of(field), absent(tree -> tree.remove(field)), field);
            }
        }
        for (String field : PublicOutputSchema.keys(PublicOutput.ContextItem.class)) {
            if (!Set.of("type", "path").contains(field)) {
                assertEquals(Set.of("items." + field), ContextDocument.read("before",
                        context(item("a", null, 1, 2, ""), with(item("b", null, 1, 2, ""), i -> i.remove(field))))
                        .absentFields(), field);
            }
        }
        for (RecordComponent component : PublicOutput.ExplainedContextMetadata.class.getRecordComponents()) {
            String field = component.getName();
            assertEquals(Set.of("metadata." + field), absent(tree -> metadata(tree).remove(field)), field);
            if (component.getType().isRecord()) {
                String child = component.getType().getRecordComponents()[0].getName();
                assertEquals(Set.of("metadata." + field + "." + child),
                        absent(tree -> nested(metadata(tree), field).remove(child)), field);
            }
        }
    }

    @Test
    void theExplainedMetadataCarryEveryKeyOfTheStandardOnes() {
        assertTrue(PublicOutputSchema.keys(PublicOutput.ExplainedContextMetadata.class)
                .containsAll(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class)));
        assertTrue(PublicOutputSchema.keys(PublicOutput.ExplainedFederatedContextMetadata.class)
                .containsAll(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class)));
    }

    @Test
    void unknownFieldsAreCountedAtEveryLevelOfTheContract() {
        Map<String, Object> tree = context(with(item("a", null, 1, 2, ""), item -> item.put("futur", 1)));
        tree.put("futur", Map.of("a", 1, "b", 2));
        nested(tree, "project").put("futur", null);
        metadata(tree).put("futur", List.of(1, 2));

        assertEquals(4, ContextDocument.read("before", tree).unknownFields());
    }

    private static Set<String> absent(Consumer<Map<String, Object>> change) {
        return ContextDocument.read("before", with(context(), change)).absentFields();
    }


    private static String refused(Consumer<Map<String, Object>> change) {
        return refusal("before", with(context(), change));
    }

    private static String refusedItem(Consumer<Map<String, Object>> change) {
        return refusal("before", context(with(item("src/App.java", null, 1, 2, "FAKE1"), change)));
    }

    private static String refusal(String name, Object tree) {
        String message = assertThrows(IllegalArgumentException.class,
                () -> ContextDocument.read(name, tree)).getMessage();
        assertFalse(message.contains("FAKE1"), message);
        return message;
    }

    /** Document valide de {@code total} valeurs : le reste est une liste sous un champ inconnu. */
    private static Map<String, Object> withValues(int total) {
        Map<String, Object> tree = context();
        tree.put("futur", new ArrayList<>(Collections.nCopies(total - count(tree) - 1, 1)));
        assertEquals(total, count(tree));
        return tree;
    }

    private static int count(Object value) {
        return 1 + switch (value) {
            case Map<?, ?> map -> map.values().stream().mapToInt(ContextDocumentTest::count).sum();
            case List<?> list -> list.stream().mapToInt(ContextDocumentTest::count).sum();
            case null, default -> 0;
        };
    }

    /** Document de {@code depth} niveaux : la racine, puis des listes sous un champ inconnu. */
    private static Map<String, Object> withDepth(int depth) {
        Object nested = 1;
        for (int level = 1; level < depth; level++) {
            nested = List.of(nested);
        }
        Map<String, Object> tree = context();
        tree.put("futur", nested);
        return tree;
    }
}
