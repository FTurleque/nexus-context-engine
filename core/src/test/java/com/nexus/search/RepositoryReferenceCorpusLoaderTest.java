package com.nexus.search;

import com.nexus.search.RepositoryReferenceCorpus.Entry;
import com.nexus.search.RepositoryReferenceCorpus.Family;
import com.nexus.search.semantic.SemanticIndexingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryReferenceCorpusLoaderTest {

    private static final int MINIMUM_QUERIES_PER_FAMILY = 8;
    private static final String EXISTING_PATH = "src/Existing.java";

    @TempDir
    Path root;

    @Test
    void keepsACompleteEntry() throws Exception {
        List<Entry> entries = load(completeCorpus());

        assertEquals(Family.values().length, entries.size());
        assertEquals(
                new Entry("requête identifiant-exact", Family.IDENTIFIANT_EXACT, List.of(EXISTING_PATH)),
                entries.get(0));
    }

    @Test
    void rejectsAnUnknownFamily() {
        String message = failure(completeCorpus() + "ma requête\tfamille-inconnue\t" + EXISTING_PATH + "\n");

        assertTrue(message.contains("ma requête"), message);
        assertTrue(message.contains("famille-inconnue"), message);
    }

    @Test
    void rejectsAFamilyWithoutAnyQuery() {
        String corpus = completeCorpus().lines()
                .filter(line -> !line.contains("langage-naturel-francais"))
                .collect(Collectors.joining("\n"));

        String message = failure(corpus);

        assertTrue(message.contains("langage-naturel-francais"), message);
    }

    @Test
    void rejectsAMissingRelevantPath() {
        String message = failure(completeCorpus() + "ma requête\tidentifiant-exact\tsrc/Moved.java\n");

        assertTrue(message.contains("ma requête"), message);
        assertTrue(message.contains("src/Moved.java"), message);
    }

    @Test
    void rejectsASupportedFileAbsentFromTheIndex() {
        List<Entry> corpus = List.of(new Entry("ma requête", Family.IDENTIFIANT_EXACT, List.of(EXISTING_PATH)));

        Set<String> otherPaths = Set.of("src/Other.java");

        String message = assertThrows(IllegalStateException.class,
                () -> RepositoryReferenceCorpus.requireIndexed(corpus, otherPaths)).getMessage();

        assertTrue(message.contains("ma requête"), message);
        assertTrue(message.contains(EXISTING_PATH), message);
        assertDoesNotThrow(() -> RepositoryReferenceCorpus.requireIndexed(corpus, Set.of(EXISTING_PATH)));
    }

    @Test
    void rejectsAFileOfAnyTypeAbsentFromTheIndex() {
        List<Entry> corpus = List.of(new Entry(
                "ma requête", Family.FICHIER_HORS_JAVA_ET_MARKDOWN, List.of("config/tool.properties")));
        Set<String> nothing = Set.of();

        String message = assertThrows(IllegalStateException.class,
                () -> RepositoryReferenceCorpus.requireIndexed(corpus, nothing)).getMessage();

        assertTrue(message.contains("config/tool.properties"), message);
    }

    @Test
    void rejectsAPathWhoseCaseDiffersFromTheRepository() {
        String message = failure(completeCorpus() + "ma requête\tidentifiant-exact\tsrc/existing.java\n");

        assertTrue(message.contains("src/existing.java"), message);
    }

    @Test
    void rejectsPathsThatAreNotRepositoryRelative() {
        for (String path : List.of("src\\Existing.java", "/src/Existing.java", "../Existing.java", "src//Existing.java")) {
            String message = failure(completeCorpus() + "ma requête\tidentifiant-exact\t" + path + "\n");

            assertTrue(message.contains("ma requête") && message.contains(path), message);
        }
    }

    @Test
    void rejectsALineWithoutThreeColumnsOrWithADuplicatedQuery() {
        assertTrue(failure(completeCorpus() + "ma requête\tidentifiant-exact\n").contains("ma requête"));
        assertTrue(failure(completeCorpus() + "ma requête\tidentifiant-exact\t \n").contains("ma requête"));
        assertTrue(failure(completeCorpus() + completeCorpus()).contains("requête identifiant-exact"));
    }

    @Test
    void readsLfAndCrlfCorporaIdentically() throws Exception {
        String unixCorpus = "# commentaire\n\n" + completeCorpus();

        assertEquals(load(unixCorpus), load(unixCorpus.replace("\n", "\r\n")));
    }

    @Test
    void repositoryCorpusIsValidAndRepresentative() throws Exception {
        Path repository = RepositoryReferenceCorpus.repositoryRoot();
        List<Entry> entries = RepositoryReferenceCorpus.loadRepositoryCorpus(repository);

        for (Family family : Family.values()) {
            long queries = entries.stream().filter(entry -> entry.family() == family).count();
            assertTrue(queries >= MINIMUM_QUERIES_PER_FAMILY, family.id() + " : " + queries + " requêtes");
        }
        for (Entry entry : entries) {
            for (String path : entry.relevantPaths()) {
                if (entry.family() == Family.FICHIER_HORS_JAVA_ET_MARKDOWN) {
                    assertFalse(path.endsWith(".java") || path.endsWith(".md"), entry.query() + " : " + path);
                }
                if (entry.family() == Family.CONTENU_AU_DELA_DE_LA_FENETRE) {
                    int length = Files.readString(repository.resolve(path)).length();
                    assertTrue(length > SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS,
                            entry.query() + " : " + path + " tient dans la fenêtre");
                }
            }
        }
    }

    private static String completeCorpus() {
        return Arrays.stream(Family.values())
                .map(family -> "requête " + family.id() + "\t" + family.id() + "\t" + EXISTING_PATH + "\n")
                .collect(Collectors.joining());
    }

    private List<Entry> load(String corpus) throws IOException {
        Path existing = root.resolve(EXISTING_PATH);
        Files.createDirectories(existing.getParent());
        Files.writeString(existing, "class Existing {}");
        return RepositoryReferenceCorpus.parse(corpus, root);
    }

    private String failure(String corpus) {
        return assertThrows(IllegalStateException.class, () -> load(corpus)).getMessage();
    }
}
