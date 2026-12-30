package com.nexus.exposure;

import com.nexus.exposure.PublicOutput.ComparedItem;
import com.nexus.exposure.PublicOutput.ContextComparison;
import com.nexus.exposure.PublicOutput.ItemChange;
import com.nexus.exposure.PublicOutput.MetadataChange;
import com.nexus.exposure.PublicOutput.ScoreComponentChange;
import com.nexus.index.FileHasher;
import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.nexus.exposure.ContextTrees.context;
import static com.nexus.exposure.ContextTrees.federated;
import static com.nexus.exposure.ContextTrees.federatedItem;
import static com.nexus.exposure.ContextTrees.item;
import static com.nexus.exposure.ContextTrees.json;
import static com.nexus.exposure.ContextTrees.map;
import static com.nexus.exposure.ContextTrees.metadata;
import static com.nexus.exposure.ContextTrees.nested;
import static com.nexus.exposure.ContextTrees.with;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Comparaison de deux sorties de contexte : appariement, écarts, champs non comparés, masquage et ordre. */
class ContextComparatorTest {

    private static final String PATH = "src/App.java";
    /** Liste voulue, écrite ici en entier : la constante du comparateur ne se justifie pas elle-même. */
    private static final Set<String> NEVER_COMPARED = Set.of(
            "durationMs", "metadata.gitContextCache", "metadata.nativeDiscoveryWork", "metadata.query",
            "metadata.taskMaterializationWork.elapsedMillis",
            "metadata.taskMaterializationWork.remainingDurationMillis",
            "project.name", "project.sourceType", "project.languages", "project.technologies",
            "project.lastIndexedAt", "project.indexStatus");

    @Test
    void anExplainedOutputComparedToItselfHasNoDifference() {
        for (Map<String, Object> tree : List.of(
                context(item(PATH, "total", 1, 5, "a"), item("README.md", null, 1, 2, "b")),
                federated(federatedItem("a", item(PATH, null, 1, 5, "a"))))) {
            ContextComparison comparison = compare(tree, tree);

            assertFalse(comparison.changed());
            assertTrue(comparison.addedItems().isEmpty() && comparison.removedItems().isEmpty()
                    && comparison.changedItems().isEmpty() && comparison.metadata().isEmpty());
            assertEquals(comparison.after().items(), comparison.unchangedItems());
            assertEquals(List.of(), comparison.notCompared());
        }
    }

    @Test
    void aSimpleAndAFederatedContextAreNotComparedTogether() {
        var simple = context();
        var federated = federated();
        assertEquals("before et after doivent être deux contextes simples ou deux contextes fédérés",
                assertThrows(IllegalArgumentException.class, () -> compare(simple, federated)).getMessage());
        assertEquals("context", compare(context(), context()).kind());
        assertEquals("context-federated", compare(federated(), federated()).kind());
    }

    // Appariement

    @Test
    void aSymbolMovedInItsFileIsChangedWithItsTwoRanges() {
        ItemChange change = onlyChange(compare(
                context(item(PATH, "total", 10, 20, "a")), context(item(PATH, "total", 14, 24, "a"))));

        assertEquals(List.of(10, 20, 14, 24), List.of(change.before().startLine(), change.before().endLine(),
                change.after().startLine(), change.after().endLine()));
    }

    @Test
    void anExcerptWithoutSymbolIsFollowedByItsContent() {
        ItemChange change = onlyChange(compare(
                context(item(PATH, null, 1, 10, "même texte")), context(item(PATH, null, 31, 40, "même texte"))));

        assertEquals(List.of(1, 31), List.of(change.before().startLine(), change.after().startLine()));
        assertNull(change.content());
    }

    @Test
    void anExcerptWhoseRangeOverlapsIsChangedAndADisjointOneIsNot() {
        onlyChange(compare(context(item(PATH, null, 1, 10, "a")), context(item(PATH, null, 10, 20, "b"))));

        ContextComparison disjoint = compare(
                context(item(PATH, null, 1, 10, "a")), context(item(PATH, null, 80, 90, "b")));
        assertEquals(1, disjoint.removedItems().getFirst().startLine());
        assertEquals(80, disjoint.addedItems().getFirst().startLine());
        assertTrue(disjoint.changedItems().isEmpty());
        ContextComparison touching = compare(
                context(item(PATH, null, 1, 10, "a")), context(item(PATH, null, 11, 20, "b")));
        assertEquals(1, touching.addedItems().size());
    }

    @Test
    void theSamePathInTwoFederatedProjectsIsNotTheSameItem() {
        ContextComparison comparison = compare(
                federated(federatedItem("a", item(PATH, null, 1, 5, "x"))),
                federated(federatedItem("b", item(PATH, null, 1, 5, "x"))));

        assertEquals("a", comparison.removedItems().getFirst().project().id());
        assertEquals("b", comparison.addedItems().getFirst().project().id());
        assertTrue(comparison.changedItems().isEmpty());
    }

    @Test
    void aProjectRegisteredAgainIsReportedAndItsItemsArePairedByPath() {
        ContextComparison comparison = compare(context(item(PATH, null, 1, 5, "x")),
                with(context(item(PATH, null, 1, 5, "x")), tree -> nested(tree, "project").put("id", "nouveau")));

        assertTrue(comparison.changed());
        assertEquals("nouveau", comparison.addedProjects().getFirst().id());
        assertEquals("reference", comparison.removedProjects().getFirst().name());
        assertEquals(1, comparison.unchangedItems());
    }

    @Test
    void theStepsApplyInOrderAndAtEqualityTheFirstLinesWin() {
        // L'égalité exacte passe avant le symbole, qui passe avant le contenu, qui passe avant le chevauchement.
        ContextComparison comparison = compare(
                context(item(PATH, "f", 1, 5, "a"), item(PATH, "f", 10, 15, "b"), item(PATH, null, 20, 30, "c")),
                context(item(PATH, "f", 10, 15, "b"), item(PATH, "f", 40, 45, "c"), item(PATH, null, 50, 60, "c")));

        assertEquals(List.of("10->10", "1->40", "20->50"), comparison.changedItems().stream()
                .map(change -> change.before().startLine() + "->" + change.after().startLine()).toList());

        ContextComparison duplicates = compare(
                context(item(PATH, "f", 1, 5, "a"), item(PATH, "f", 1, 5, "a"), item(PATH, "f", 1, 5, "a")),
                context(item(PATH, "f", 1, 5, "a"), item(PATH, "f", 1, 5, "a")));
        assertEquals(2, duplicates.unchangedItems());
        assertEquals(3, duplicates.removedItems().getFirst().rank());
    }

    @Test
    void everyItemIsCountedOnceAndTheInverseComparisonGivesTheSamePairs() {
        List<Map<String, Object>> before = new ArrayList<>();
        List<Map<String, Object>> after = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            before.add(item(PATH, index % 3 == 0 ? "s" + index % 4 : null, index, index + index % 7, "c" + index % 5));
            after.add(item(PATH, index % 4 == 0 ? "s" + index % 3 : null, 60 - index, 61, "c" + index % 11));
        }
        Map<String, Object> left = with(context(), tree -> tree.put("items", before));
        Map<String, Object> right = with(context(), tree -> tree.put("items", after));

        ContextComparison comparison = compare(left, right);

        int paired = comparison.changedItems().size() + comparison.unchangedItems();
        assertEquals(comparison.after().items(), comparison.addedItems().size() + paired);
        assertEquals(comparison.before().items(), comparison.removedItems().size() + paired);
        ContextComparison inverse = compare(right, left);
        assertEquals(0, comparison.unchangedItems());
        assertEquals(comparison.changedItems().stream()
                        .map(change -> change.before().rank() + "/" + change.after().rank()).sorted().toList(),
                inverse.changedItems().stream()
                        .map(change -> change.after().rank() + "/" + change.before().rank()).sorted().toList());
        assertEquals(comparison.addedItems(), inverse.removedItems());
        assertEquals(comparison.removedItems(), inverse.addedItems());
        List<Integer> ranks = IntStream.rangeClosed(1, 40).boxed().toList();
        assertEquals(ranks, Stream.concat(comparison.addedItems().stream(), comparison.changedItems().stream()
                .map(ItemChange::after)).map(ComparedItem::rank).sorted().toList());
        assertEquals(ranks, Stream.concat(comparison.removedItems().stream(), comparison.changedItems().stream()
                .map(ItemChange::before)).map(ComparedItem::rank).sorted().toList());
    }

    // Écarts des éléments

    @Test
    void onlyTheScoreComponentThatDiffersIsReported() {
        ItemChange change = onlyChange(compare(context(item(PATH, null, 1, 5, "a")),
                context(with(item(PATH, null, 1, 5, "a"), item -> nested(item, "scoreComponents").put("graph", 0.5d),
                        item -> item.put("score", 0.8d)))));

        assertEquals(1, change.scoreComponents().size());
        ScoreComponentChange graph = change.scoreComponents().getFirst();
        assertEquals("graph", graph.component());
        assertEquals(List.of(0.2d, 0.5d), List.of(graph.before(), graph.after()));
        assertEquals(0.3d, graph.delta(), 1e-9);
        assertEquals(0.3d, change.scoreDelta(), 1e-9);
    }

    @Test
    void aComponentThatAppearsHasNeitherPreviousValueNorDelta() {
        ItemChange change = onlyChange(compare(context(item(PATH, null, 1, 5, "a")), context(with(
                item(PATH, null, 1, 5, "a"), item -> nested(item, "scoreComponents").put("semantic", 0.4d)))));

        assertEquals(List.of(new ScoreComponentChange("semantic", null, 0.4d, null)), change.scoreComponents());
    }

    @Test
    void twoItemsWhoseOrderIsReversedAreChangedByTheirRanksOnly() {
        Map<String, Object> first = item("a.md", null, 1, 5, "a");
        Map<String, Object> second = item("b.md", null, 1, 5, "b");

        ContextComparison comparison = compare(context(first, second), context(second, first));

        assertEquals(List.of("2->1", "1->2"), comparison.changedItems().stream()
                .map(change -> change.before().rank() + "->" + change.after().rank()).toList());
        for (ItemChange change : comparison.changedItems()) {
            assertEquals(List.of(), change.scoreComponents());
            assertEquals(0.0d, change.scoreDelta());
            assertNull(change.content());
        }
    }

    /** Un champ ajouté au record sans être restitué fait échouer ce test. */
    @Test
    void everyFieldOfAnItemThatDiffersIsVisibleInItsChange() {
        for (RecordComponent component : PublicOutput.ContextItem.class.getRecordComponents()) {
            String field = component.getName();
            if (field.equals("path")) {
                continue;
            }
            Object other = switch (component.getType().getSimpleName()) {
                case "String" -> "autre";
                case "int" -> 3;
                case "boolean" -> true;
                case "double" -> 0.9d;
                case "SortedMap" -> Map.of("graph", 0.9d);
                default -> List.of("autre raison");
            };
            ItemChange change = onlyChange(compare(context(item(PATH, "s", 1, 5, "a")),
                    context(with(item(PATH, "s", 1, 5, "a"), item -> item.put(field, other)))));

            assertTrue(!change.before().equals(change.after()) || !change.scoreComponents().isEmpty()
                    || !change.addedReasons().isEmpty() || change.content() != null, field);
        }
    }

    @Test
    void aChangedContentGivesItsTwoFingerprintsAndNeverItsText() {
        ContextComparison comparison = compare(context(item(PATH, "s", 1, 5, "ligne FAKE1\nsuite")),
                context(item(PATH, "s", 1, 5, "ligne FAKE2\nsuite")));

        ItemChange change = onlyChange(comparison);
        assertEquals(sha256("ligne FAKE1\nsuite"), change.content().beforeSha256());
        assertEquals(sha256("ligne FAKE2\nsuite"), change.content().afterSha256());
        assertFalse(json(comparison).contains("FAKE") || json(comparison).contains("suite"), json(comparison));
    }

    @Test
    void aContentRemovedByTheCallerIsNotComparedAndTheOtherFieldsAre() {
        ContextComparison comparison = compare(
                context(with(item(PATH, "s", 1, 5, "a"), item -> item.remove("content"))),
                context(with(item(PATH, "s", 1, 6, "a"), item -> item.remove("content"))));

        assertEquals(List.of("items.content"), comparison.notCompared());
        assertNull(onlyChange(comparison).content());
        assertEquals(6, onlyChange(comparison).after().endLine());
    }

    // Raisons et exclusions

    @Test
    void reasonsAndExclusionsAreComparedBetweenTwoExplainedContexts() {
        ContextComparison comparison = compare(context(item(PATH, null, 1, 5, "a")),
                with(context(with(item(PATH, null, 1, 5, "a"), item -> item.put("reasons", List.of("nouvelle")))),
                        tree -> tree.put("excluded", List.of("b.md : budget épuisé"))));

        assertEquals(List.of("b.md : budget épuisé"), comparison.addedExclusions());
        assertEquals(List.of(), comparison.removedExclusions());
        assertEquals(List.of("nouvelle"), onlyChange(comparison).addedReasons());
        assertEquals(List.of("raison commune"), onlyChange(comparison).removedReasons());
        assertEquals(List.of(), comparison.notCompared());
    }

    @Test
    void reasonsAndExclusionsAreNamedAsNotComparedWhenOneContextIsNotExplained() {
        Map<String, Object> plain = with(context(with(item(PATH, null, 1, 5, "a"),
                        item -> item.put("reasons", List.of()), item -> item.put("score", 0.4d))),
                tree -> tree.put("explain", false), tree -> metadata(tree).put("excludedItems", 0));
        Map<String, Object> explained = with(context(with(item(PATH, null, 1, 5, "a"),
                        item -> nested(item, "scoreComponents").put("graph", 0.3d))),
                tree -> tree.put("excluded", List.of("b.md")));

        ContextComparison comparison = compare(plain, explained);

        assertEquals(List.of("excluded", "items.reasons", "metadata.excludedItems"), comparison.notCompared());
        assertEquals(List.of(), comparison.addedExclusions());
        assertEquals(List.of(), onlyChange(comparison).addedReasons());
        assertEquals(0.1d, onlyChange(comparison).scoreDelta(), 1e-9);
        assertEquals(List.of("graph"), onlyChange(comparison).scoreComponents().stream()
                .map(ScoreComponentChange::component).toList());
        assertEquals(List.of(), comparison.metadata());
        assertEquals(List.of("excluded", "items.reasons"), compare(plain, plain).notCompared());
    }

    // Demande, budget et métadonnées

    @Test
    void aBudgetChangeIsRenderedOnBothSides() {
        ContextComparison comparison = compare(with(context(), tree -> tree.put("tokenBudget", 2000)),
                with(context(), tree -> tree.put("tokenBudget", 4000)));

        assertTrue(comparison.changed());
        assertEquals(2000, comparison.before().tokenBudget());
        assertEquals(4000, comparison.after().tokenBudget());
        for (String field : List.of("query", "explain", "estimatedTokens")) {
            assertTrue(compare(context(), with(context(), tree -> tree.put(field,
                    field.equals("query") ? "autre" : field.equals("explain") ? (Object) false : 7))).changed(), field);
        }
    }

    @Test
    void durationsAndGitCacheCountersAreNotADifference() {
        ContextComparison comparison = compare(context(), with(context(), tree -> tree.put("durationMs", 99),
                tree -> nested(metadata(tree), "gitContextCache").put("hits", 99),
                tree -> nested(nested(tree, "metadata"), "nativeDiscoveryWork").put("elapsedMillis", 99),
                tree -> nested(nested(tree, "metadata"), "taskMaterializationWork").put("elapsedMillis", 99),
                tree -> nested(nested(tree, "metadata"), "taskMaterializationWork").put("remainingDurationMillis", 99),
                tree -> nested(tree, "project").put("lastIndexedAt", "2026-12-30T00:00:00Z")));

        assertFalse(comparison.changed(), json(comparison));
        assertEquals(List.of(), comparison.notCompared());
    }

    @Test
    void anotherOrderOfTheSameValuesIsNotADifferenceAndARepetitionIsOne() {
        Map<String, Object> before = listed(List.of("a", "b"));

        assertFalse(compare(before, listed(List.of("b", "a"))).changed());
        ContextComparison repeated = compare(before, listed(List.of("a", "b", "a")));
        assertEquals(List.of("a"), repeated.addedExclusions());
        assertEquals(List.of("a"), repeated.changedItems().getFirst().addedReasons());
        assertEquals(List.of("a"), repeated.metadata().getFirst().added());
    }

    private static Map<String, Object> listed(List<String> values) {
        return with(context(with(item(PATH, null, 1, 5, "a"), item -> item.put("reasons", values))),
                tree -> tree.put("excluded", values), tree -> metadata(tree).put("skillsSelected", values));
    }

    @Test
    void theOtherFieldsOfAProjectAreNeitherComparedNorNamed() {
        ContextComparison comparison = compare(context(), with(context(),
                tree -> nested(tree, "project").put("name", "renommé"),
                tree -> nested(tree, "project").put("languages", List.of("go")),
                tree -> nested(tree, "project").remove("indexStatus")));

        assertFalse(comparison.changed(), json(comparison));
        assertEquals(List.of(), comparison.notCompared());
    }

    @Test
    void aSkillAddedToAListIsTheOnlyValueReported() {
        ContextComparison comparison = compare(context(), with(context(),
                tree -> metadata(tree).put("skillsSelected", List.of("skills/nouveau/SKILL.md", "skills/retenu/SKILL.md"))));

        assertEquals(List.of(new MetadataChange("skillsSelected", null, null,
                List.of("skills/nouveau/SKILL.md"), List.of())), comparison.metadata());
        assertTrue(comparison.changed());
    }

    @Test
    void theFieldsThatAreNeverComparedAreExactlyThese() {
        assertEquals(NEVER_COMPARED, ContextComparator.NEVER_COMPARED);
    }

    /** L'exemple d'élément fédéré ne varie que par son élément : un champ de plus à cette enveloppe doit y venir. */
    @Test
    void aFederatedItemIsOnlyAProjectAndAnItem() {
        assertEquals(List.of("project", "item"), PublicOutputSchema.keys(PublicOutput.FederatedContextItem.class));
    }

    /** Un champ ajouté au contrat échoue ici tant que {@code ContextComparator} ne le compare pas ou ne l'écarte pas. */
    @Test
    void everyFieldOfTheContractIsReportedOrNeverCompared() {
        TreeMap<String, Type> simple = new TreeMap<>();
        collect(PublicOutput.Context.class, "", simple);
        TreeMap<String, Type> federated = new TreeMap<>();
        collect(PublicOutput.FederatedContext.class, "", federated);
        TreeSet<String> ignored = new TreeSet<>();
        for (Map<String, Object> base : List.of(context(), federated())) {
            for (Map.Entry<String, Type> field : (base.containsKey("project") ? simple : federated).entrySet()) {
                String path = field.getKey();
                Map<String, Object> before = map(base);
                Map<String, Object> after = map(base);
                set(before, path, sample(field.getValue(), 1));
                set(after, path, sample(field.getValue(), 2));

                boolean changed = compare(before, after).changed();

                List<String> exclusions = NEVER_COMPARED.stream()
                        .filter(name -> path.equals(name) || path.startsWith(name + ".")).toList();
                assertEquals(exclusions.isEmpty(), changed,
                        path + " : à comparer dans ContextComparator, ou à ajouter à NEVER_COMPARED");
                ignored.addAll(exclusions);
            }
        }
        assertEquals(NEVER_COMPARED, ignored, "champ jamais comparé absent du contrat");
    }

    @Test
    void aProjectOfAFederatedMetadataTableIsNamedByItsKey() {
        ContextComparison comparison = compare(federated(), with(federated(),
                tree -> nested(metadata(tree), "allocationByProject").put("nouveau", 7)));

        assertEquals(List.of(new MetadataChange("allocationByProject.nouveau", null, "7", List.of(), List.of())),
                comparison.metadata());
    }

    @Test
    void theProjectsNotServedOfAFederatedContextAreCompared() {
        ContextComparison comparison = compare(federated(), with(federated(),
                tree -> tree.put("unservedProjects", tree.get("projects"))));

        assertTrue(comparison.changed());
        assertEquals("reference", comparison.after().unservedProjects().getFirst().name());
    }

    // Versions du schéma

    @Test
    void aFieldAbsentFromAnOlderVersionIsNamedAndNotAChange() {
        ContextComparison comparison = compare(
                context(with(item(PATH, null, 1, 5, "a"), item -> item.remove("origin"), item -> item.remove("trust"))),
                context(item(PATH, null, 1, 5, "a")));

        assertEquals(List.of("items.origin", "items.trust"), comparison.notCompared());
        assertFalse(comparison.changed());
        assertFalse(compare(with(context(), tree -> tree.remove("metadata")), context()).changed());
        assertEquals(List.of("metadata.nativeDiscoveryLimits", "query", "tokenBudget"), compare(context(),
                with(context(), tree -> metadata(tree).remove("nativeDiscoveryLimits"), tree -> tree.remove("query"),
                        tree -> tree.remove("tokenBudget"))).notCompared());
    }

    @Test
    void anUnknownKeyIsCountedForItsDocumentAndNeverNamed() {
        ContextComparison comparison = compare(context(),
                with(context(), tree -> metadata(tree).put("cleFuture", 1)));

        assertEquals(0, comparison.before().unknownFields());
        assertEquals(1, comparison.after().unknownFields());
        assertFalse(comparison.changed());
        assertFalse(json(comparison).contains("cleFuture"));
    }

    // Texte non fiable

    @Test
    void aSecretIsMaskedInEveryRestoredText() {
        String secret = "password = \"FAKE1\"";
        ContextComparison comparison = compare(context(), with(
                context(with(item("src/App.java", secret, 1, 5, secret), item -> item.put("type", secret),
                        item -> item.put("origin", secret), item -> item.put("trust", secret))),
                tree -> tree.put("query", secret), tree -> tree.put("excluded", List.of(secret)),
                tree -> nested(tree, "project").put("id", secret), tree -> nested(tree, "project").put("name", secret),
                tree -> metadata(tree).put("skillsSelected", List.of(secret)),
                tree -> metadata(tree).put("tokenEstimator", secret)));

        assertTrue(json(comparison).contains("[REDACTED]"));
        assertFalse(json(comparison).contains("FAKE1"), json(comparison));

        ItemChange reason = onlyChange(compare(context(item(PATH, "s", 1, 5, "a")), context(with(
                item(PATH, "s", 1, 5, "a"), item -> item.put("reasons", List.of("raison commune", secret)),
                item -> nested(item, "scoreComponents").put(secret, 1.0d)))));
        assertFalse(json(reason).contains("FAKE1"), json(reason));
        assertEquals(1, reason.addedReasons().size());
    }

    @Test
    void aTextRefusedByTheRedactionIsMaskedEntirely() {
        String refused = "ghp_" + "F".repeat(300);

        ContextComparison comparison = compare(context(), with(context(),
                tree -> tree.put("excluded", List.of(refused)), tree -> tree.put("query", refused)));

        assertEquals(List.of("[REDACTED]"), comparison.addedExclusions());
        assertEquals("[REDACTED]", comparison.after().query());
    }

    @Test
    void anInternalPathIsNeverRestored() {
        ContextComparison comparison = compare(context(), with(context(),
                tree -> tree.put("excluded", List.of("lecture refusée : /home/bob/FAKE.java")),
                tree -> metadata(tree).put("nativeCustomizationsDetected", Map.of("C:\\Users\\bob", List.of("/home/bob/x")))));

        assertEquals(List.of("[INTERNAL_PATH]"), comparison.addedExclusions());
        assertEquals("nativeCustomizationsDetected.[INTERNAL_PATH]", comparison.metadata().getFirst().key());
        assertFalse(json(comparison).contains("bob"), json(comparison));
    }

    @Test
    void anInternalPathIsMaskedInEveryIdentifierAndAnOrdinaryOneIsKept() {
        for (String path : List.of("/home/bob/App.java", "C:\\Users\\bob\\App.java")) {
            Map<String, Object> hostile = with(item(PATH, path, 1, 5, "a"), item -> item.put("type", path),
                    item -> item.put("origin", path), item -> item.put("trust", path),
                    item -> nested(item, "scoreComponents").put(path, 1.0d));
            Map<String, Object> project = with(federatedItem(path, hostile),
                    element -> nested(element, "project").put("name", path));
            ContextComparison added = compare(federated(), with(federated(project),
                    tree -> tree.put("projects", List.of(project.get("project"))),
                    tree -> tree.put("unservedProjects", List.of(project.get("project")))));
            ContextComparison changed = compare(context(item(PATH, null, 1, 5, "a")), context(hostile));

            assertFalse(json(added).contains("bob"), json(added));
            assertFalse(json(changed).contains("bob"), json(changed));
            assertEquals("[INTERNAL_PATH]", added.addedItems().getFirst().symbol());
        }
        for (String symbol : List.of("com.acme.App#total(int, String)", "total, subtotal", "operator/", "List<String[]>")) {
            assertEquals(symbol, compare(context(), context(item(PATH, symbol, 1, 5, "a"))).addedItems().getFirst().symbol());
        }
        assertEquals("où est /home/bob ?", compare(context(), with(context(),
                tree -> tree.put("query", "où est /home/bob ?"))).after().query());
    }

    // Déterminisme

    @Test
    void theOrderOfTheInputKeysDoesNotChangeTheAnswer() {
        Map<String, Object> before = context(item(PATH, "s", 1, 5, "a"), item("b.md", null, 1, 5, "b"));
        Map<String, Object> after = with(context(item("c.md", null, 1, 5, "c"),
                        with(item(PATH, "s", 2, 6, "z"), item -> nested(item, "scoreComponents").put("b", 1),
                                item -> nested(item, "scoreComponents").put("a", 1.0d))),
                tree -> metadata(tree).put("skillsSelected", List.of()), tree -> metadata(tree).put("gitBudget", 1));

        String expected = json(compare(before, after));

        assertEquals(expected, json(compare(reversed(before), reversed(after))));
        ContextComparison comparison = compare(before, after);
        assertEquals(List.of("a", "b"), comparison.changedItems().getFirst().scoreComponents().stream()
                .map(ScoreComponentChange::component).toList());
        assertEquals(List.of("gitBudget", "skillsSelected"),
                comparison.metadata().stream().map(MetadataChange::key).toList());
        assertEquals(List.of(2), comparison.removedItems().stream().map(ComparedItem::rank).toList());
    }

    private static ContextComparison compare(Map<String, Object> before, Map<String, Object> after) {
        return PublicOutputProjection.contextComparison(before, after);
    }

    private static ItemChange onlyChange(ContextComparison comparison) {
        assertTrue(comparison.changed());
        assertEquals(1, comparison.changedItems().size(), json(comparison));
        assertTrue(comparison.addedItems().isEmpty() && comparison.removedItems().isEmpty(), json(comparison));
        return comparison.changedItems().getFirst();
    }

    private static String sha256(String content) {
        return FileHasher.sha256(content.getBytes(StandardCharsets.UTF_8));
    }

    /** Champs scalaires et listes du contrat, par chemin pointé ; un record est parcouru. */
    private static void collect(Class<?> type, String prefix, Map<String, Type> fields) {
        for (RecordComponent component : type.getRecordComponents()) {
            Class<?> declared = component.getType();
            if (declared.isSealed()) {
                declared = Arrays.stream(declared.getPermittedSubclasses())
                        .max(Comparator.comparingInt(variant -> variant.getRecordComponents().length)).orElseThrow();
            }
            if (declared.isRecord()) {
                collect(declared, prefix + component.getName() + ".", fields);
            } else {
                fields.put(prefix + component.getName(), component.getGenericType());
            }
        }
    }

    /** Valeur du type du contrat ; deux variantes différentes donnent deux valeurs différentes. */
    private static Object sample(Type type, int variant) {
        if (type instanceof ParameterizedType generic) {
            Type element = generic.getActualTypeArguments()[generic.getActualTypeArguments().length - 1];
            return generic.getActualTypeArguments().length == 1 ? List.of(sample(element, variant))
                    : Map.of("clé", sample(element, variant));
        }
        return switch (((Class<?>) type).getSimpleName()) {
            case "int", "long", "Integer" -> variant;
            case "double" -> variant / 4.0d;
            case "boolean" -> variant == 1;
            case "String" -> "valeur-" + variant;
            case "Project" -> with(ContextTrees.reference("context.json"), tree ->
                    nested(tree, "project").put("id", "projet-" + variant)).get("project");
            case "ContextItem" -> item("f" + variant + ".md", null, 1, 2, "");
            case "FederatedContextItem" -> federatedItem("a", item("f" + variant + ".md", null, 1, 2, ""));
            default -> throw new IllegalStateException("Type de contrat sans exemple : " + type);
        };
    }

    private static void set(Map<String, Object> tree, String path, Object value) {
        int dot = path.indexOf('.');
        if (dot < 0) {
            tree.put(path, value);
        } else {
            set(nested(tree, path.substring(0, dot)), path.substring(dot + 1), value);
        }
    }

    private static Object reversedValue(Object value) {
        return switch (value) {
            case Map<?, ?> map -> reversed(map(map));
            case List<?> list -> list.stream().map(ContextComparatorTest::reversedValue).toList();
            case null -> null;
            default -> value;
        };
    }

    private static Map<String, Object> reversed(Map<String, Object> tree) {
        List<String> keys = new ArrayList<>(tree.keySet());
        Collections.reverse(keys);
        Map<String, Object> copy = new LinkedHashMap<>();
        keys.forEach(key -> copy.put(key, reversedValue(tree.get(key))));
        assertNotEquals(List.of(), keys);
        return copy;
    }
}
