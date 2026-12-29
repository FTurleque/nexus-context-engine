package com.nexus.search;

import com.nexus.search.RepositoryReferenceCorpus.Entry;
import com.nexus.search.RepositoryReferenceCorpus.Family;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La tête porte un fichier de plus que le départ, plus proche des requêtes que la réponse attendue. */
class RepositoryReferenceMeasurementTest {

    private static final String SHARED = "src/Gadget.java";
    private static final String ADDED = "src/GadgetFactory.java";
    private static final String IGNORE_FILE = ".nexusignore";

    @TempDir
    Path temporaryDirectory;

    private Path start;
    private Path head;
    private String startValues;

    @BeforeEach
    void writeTrees() throws IOException {
        start = temporaryDirectory.resolve("start");
        head = temporaryDirectory.resolve("head");
        for (Path tree : List.of(start, head)) {
            write(tree, SHARED, "class Gadget {}");
            write(tree, IGNORE_FILE, "core/\n");
        }
        write(head, ADDED, "class GadgetFactory { Gadget gadget() { return new Gadget(); } }");
        write(start, "core/src/test/resources/corpus/repository-reference-queries.tsv", Arrays.stream(Family.values())
                .map(family -> "gadget " + family.id() + "\t" + family.id() + "\t" + SHARED + "\n")
                .collect(Collectors.joining()));
        startValues = RepositoryReferenceReport.of(RepositoryReferenceCorpus.loadStartCorpus(start).stream()
                .map(entry -> new RepositoryReferenceReport.Result(entry, List.of(SHARED)))
                .toList()).toBaselineTsv();
        writeStartValues(startValues);
    }

    @Test
    void measuresTheFilesOfTheStartWithoutThoseTheHeadAdds() throws Exception {
        RepositoryReferenceMeasurement.Search compared = compare(startValues, new ArrayList<>());

        assertEquals(Set.of(SHARED, IGNORE_FILE), compared.indexedPaths());
        for (RepositoryReferenceReport.Result result : compared.results()) {
            assertEquals(List.of(SHARED), result.rankedPaths(), result.entry().query());
        }
        assertTrue(Files.isRegularFile(head.resolve(RepositoryReferenceCorpus.REPORTS).resolve("comparison.tsv")));

        List<Entry> corpus = RepositoryReferenceCorpus.loadStartCorpus(start);
        RepositoryReferenceMeasurement.Search alone =
                RepositoryReferenceMeasurement.search(head, corpus, temporaryDirectory.resolve("head-home"));
        assertEquals(Set.of(SHARED, ADDED, IGNORE_FILE), alone.indexedPaths());
        for (RepositoryReferenceReport.Result result : alone.results()) {
            assertTrue(result.rankedPaths().contains(ADDED), "the added file must compete: " + result.rankedPaths());
        }
    }

    @Test
    void logsTheGapsToTheReferenceWithoutFailing() throws Exception {
        List<String> log = new ArrayList<>();
        String line = Family.IDENTIFIANT_EXACT.id() + "\t3\tmrr\t";
        String higherReference = startValues.replace(line + "1.000000", line + "1.100000");

        compare(higherReference, log);

        assertEquals(List.of("Écart accepté à la référence : identifiant-exact mrr@3 : mesuré 1.000000 < référence 1.100000"),
                log.subList(1, log.size()));
        assertTrue(log.get(0).contains("identifiant-exact\tmrr@3\t1.000000\t1.000000\t1.100000"), log.get(0));
    }

    @Test
    void failsUnderTheStartAfterWritingTheComparison() throws Exception {
        String line = Family.IDENTIFIANT_EXACT.id() + "\t3\tmrr\t";
        writeStartValues(startValues.replace(line + "1.000000", line + "1.100000"));

        String message = assertThrows(AssertionError.class, () -> compare(startValues, new ArrayList<>())).getMessage();

        assertTrue(message.contains("identifiant-exact mrr@3 : mesuré 1.000000 < départ 1.100000"), message);
        assertTrue(Files.isRegularFile(head.resolve(RepositoryReferenceCorpus.REPORTS).resolve("comparison.tsv")));
    }

    @Test
    void anUnmeasuredStartLeavesNoEarlierReport() throws Exception {
        write(head, RepositoryReferenceCorpus.REPORTS + "/comparison.tsv", "ancien rapport");
        Files.delete(start.resolve(RepositoryReferenceCorpus.REPORTS).resolve("baseline.tsv"));

        assertThrows(IllegalStateException.class, () -> compare(startValues, new ArrayList<>()));

        assertFalse(Files.exists(head.resolve(RepositoryReferenceCorpus.REPORTS).resolve("comparison.tsv")));
    }

    private RepositoryReferenceMeasurement.Search compare(String reference, List<String> log) throws Exception {
        return RepositoryReferenceMeasurement.run(
                head, Optional.of(start), reference, temporaryDirectory.resolve("nexus-home"), log::add);
    }

    private void writeStartValues(String values) throws IOException {
        write(start, RepositoryReferenceCorpus.REPORTS + "/baseline.tsv", values);
    }

    private static void write(Path root, String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
