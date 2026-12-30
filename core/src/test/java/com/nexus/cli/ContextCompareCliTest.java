package com.nexus.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.config.NexusPaths;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.nexus.exposure.ContextTrees.context;
import static com.nexus.exposure.ContextTrees.federated;
import static com.nexus.exposure.ContextTrees.federatedItem;
import static com.nexus.exposure.ContextTrees.item;
import static com.nexus.exposure.ContextTrees.json;
import static com.nexus.exposure.ContextTrees.metadata;
import static com.nexus.exposure.ContextTrees.nested;
import static com.nexus.exposure.ContextTrees.with;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Commande {@code context-compare} : sans état, bornée avant désérialisation, sans valeur recopiée en erreur. */
class ContextCompareCliTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX = ContextCompareCommand.MAX_DOCUMENT_BYTES;
    private static final String HOME = "/home/bob/App.java";
    private static final String USERS = "C:\\Users\\bob\\App.java";
    private static final Map<String, Object> BEFORE = context(item("src/App.java", "total", 10, 20, "a"));
    private static final Map<String, Object> AFTER = with(context(item("src/App.java", "total", 14, 24, "b")),
            tree -> tree.put("tokenBudget", 4000));

    @TempDir
    Path temporary;

    private Path home;
    private String previousHome;

    @BeforeEach
    void useAHomeThatDoesNotExist() {
        home = temporary.resolve("home");
        previousHome = System.getProperty(NexusPaths.HOME_PROPERTY);
        System.setProperty(NexusPaths.HOME_PROPERTY, home.toString());
    }

    @AfterEach
    void theHomeIsNeverCreated() {
        if (previousHome == null) {
            System.clearProperty(NexusPaths.HOME_PROPERTY);
        } else {
            System.setProperty(NexusPaths.HOME_PROPERTY, previousHome);
        }
        assertFalse(Files.exists(home));
    }

    @Test
    void differencesAreASuccess() throws Exception {
        Result result = compare(json(BEFORE), json(AFTER));

        assertEquals(NexusCli.EXIT_SUCCESS, result.exitCode(), result.stderr());
        JsonNode comparison = JSON.readTree(result.stdout());
        assertEquals("context-compare", comparison.path("command").asText());
        assertTrue(comparison.path("changed").asBoolean());
    }

    @Test
    void theHumanRenderingListsWhatChanged() throws Exception {
        Map<String, Object> before = context(item("src/App.java", "total", 10, 20, "a"), item("b.md", null, 1, 2, "b"));

        String text = run(file("b", json(before)), file("a", json(AFTER))).stdout();

        assertTrue(text.contains("0 ajouté(s), 1 retiré(s), 1 modifié(s), 0 inchangé(s)"), text);
        assertTrue(text.contains("Budget : 901 -> 4000"), text);
        assertTrue(text.contains("- [2] FILE b.md:1-2"), text);
        assertTrue(text.contains("SYMBOL src/App.java#total:10-20 -> SYMBOL src/App.java#total:14-24"), text);
        assertTrue(text.contains("contenu modifié"), text);
        assertTrue(run(file("x", json(BEFORE)), file("y", json(BEFORE))).stdout().contains("aucune différence"));
    }

    @Test
    void theHumanRenderingShowsAnAbsentFieldAsNotComparedAndNotAsAChange() throws Exception {
        Map<String, Object> older = with(context(with(item("src/App.java", "total", 14, 24, "a"),
                item -> item.remove("trust"))), tree -> tree.remove("tokenBudget"));

        String text = run(file("b", json(older)), file("a", json(AFTER))).stdout();

        assertTrue(text.contains("Non comparé : items.trust, tokenBudget"), text);
        assertFalse(text.contains("Budget :") || text.contains("confiance"), text);
    }

    @Test
    void aSymbolWithControlCharactersIsNeutralizedInTheTerminal() throws Exception {
        String text = run(file("b", json(context())),
                file("a", json(context(item("a.md", "\u001b[31mrouge", 1, 2, ""))))).stdout();

        assertFalse(text.contains("\u001b"), text);
        assertTrue(text.contains("\\u001B[31mrouge"), text);
    }

    /** Un saut de ligne, une tabulation ou un caractère bidirectionnel ne forge ni ligne ni ordre d'affichage. */
    @Test
    void aValueCannotForgeALineOfTheHumanRendering() throws Exception {
        Map<String, Object> after = context(item("a.md", "x\n+ [9] FORGE\ty\u202Ez\u2066\u061C\u200E\u200F\u2028\u2029", 1, 2, ""));

        String text = run(file("b", json(context())), file("a", json(after))).stdout();

        assertEquals(2, text.lines().count(), text);
        assertTrue(text.contains("x\\u000A+ [9] FORGE\\u0009y\\u202Ez\\u2066\\u061C\\u200E\\u200F\\u2028\\u2029:1-2"), text);
    }

    /** Deux valeurs différentes que le masquage rend égales sont annoncées, sans être montrées. */
    @Test
    void aDifferenceHiddenByTheMaskingIsAnnounced() throws Exception {
        assertEquals(List.of("Métadonnée tokenEstimator : valeurs différentes, masquées"),
                differences(estimator(HOME),
                        estimator(USERS)));
        assertEquals(List.of("~ [1 -> 1] SYMBOL a.md#[INTERNAL_PATH]:1-2", "    valeurs différentes, masquées"),
                differences(context(item("a.md", HOME, 1, 2, "")),
                        context(item("a.md", USERS, 1, 2, ""))));
        assertEquals(List.of("Requête ou projets non servis : valeurs différentes, masquées"),
                differences(with(context(), tree -> tree.put("query", "password = \"FAKE1\"")),
                        with(context(), tree -> tree.put("query", "password = \"FAKE2\""))));
    }

    /** Une valeur masquée mais égale, ou une différence visible, n'appelle pas la mention. */
    @Test
    void anEqualMaskedValueOrAVisibleDifferenceIsNotAnnouncedAsMasked() throws Exception {
        Map<String, Object> moved = context(item("a.md", HOME, 1, 2, ""), item("b.md", HOME, 1, 2, ""));
        Map<String, Object> reversed = context(item("b.md", HOME, 1, 2, ""), item("a.md", HOME, 1, 2, ""));

        assertEquals(List.of(), differences(context(item("a.md", HOME, 1, 2, "")), context(item("a.md", HOME, 1, 2, ""))));
        assertEquals(List.of("~ [2 -> 1] SYMBOL b.md#[INTERNAL_PATH]:1-2", "~ [1 -> 2] SYMBOL a.md#[INTERNAL_PATH]:1-2"),
                differences(moved, reversed));
        assertEquals(List.of("~ [1 -> 1] FILE a.md:1-?", "    élément : FILE a.md:3-? -> FILE a.md:1-?",
                        "Non comparé : items.endLine"),
                differences(withoutEnd(3), withoutEnd(1)));
    }

    /** Seul l'identifiant d'un projet est comparé : à noms égaux, c'est lui qui montre la différence. */
    @Test
    void unservedProjectsOfTheSameNameAreShownByTheirIdentifiers() throws Exception {
        assertEquals(List.of("Projets non servis : [a] -> [b]"), differences(unserved("a"), unserved("b")));
        assertEquals(List.of(), differences(unserved("a", "b"), unserved("b", "a")));
    }

    private static Map<String, Object> unserved(String... ids) {
        return with(federated(), tree -> tree.put("unservedProjects", Arrays.stream(ids)
                .map(id -> with(federatedItem(id, item("a.md", null, 1, 2, "")),
                        element -> nested(element, "project").put("name", "même")).get("project")).toList()));
    }

    private static Map<String, Object> withoutEnd(int startLine) {
        return context(with(item("a.md", null, startLine, 5, "a"), item -> item.remove("endLine")));
    }

    private static Map<String, Object> estimator(String value) {
        return with(context(), tree -> metadata(tree).put("tokenEstimator", value));
    }

    /** Lignes du rendu humain qui suivent la synthèse. */
    private List<String> differences(Map<String, Object> before, Map<String, Object> after) throws Exception {
        return run(file("b", json(before)), file("a", json(after))).stdout().lines().skip(1).toList();
    }

    @Test
    void aProjectWithoutNameIsShownByItsIdentifier() throws Exception {
        Map<String, Object> unnamed = with(federatedItem("projet-a", item("a.md", null, 1, 2, "")),
                element -> nested(element, "project").remove("name"));
        Map<String, Object> after = with(federated(unnamed),
                tree -> tree.put("projects", List.of(unnamed.get("project"))),
                tree -> tree.put("unservedProjects", List.of(unnamed.get("project"))));

        String text = run(file("b", json(federated())), file("a", json(after))).stdout();

        assertTrue(text.contains("[projet-a] FILE a.md"), text);
        assertTrue(text.contains("+ projet projet-a"), text);
        assertTrue(text.contains("Projets non servis : [] -> [projet-a]"), text);
        assertFalse(text.contains("null"), text);
    }

    /** Ouvrir un tube sans écrivain bloque : le type du fichier est donc vérifié avant l'ouverture. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aPipeIsRefusedWithoutBlocking() throws Exception {
        Path pipe = temporary.resolve("pipe.json");
        assertEquals(0, new ProcessBuilder("/usr/bin/mkfifo", pipe.toString()).start().waitFor());
        Path valid = file("valid", json(BEFORE));

        Result result = assertTimeoutPreemptively(Duration.ofSeconds(20), () -> run(pipe, valid, "--json"));

        assertEquals(NexusCli.EXIT_RUNTIME_ERROR, result.exitCode());
        assertTrue(result.stderr().contains("Document before illisible"), result.stderr());
    }

    @Test
    void twoFilesAtTheBoundAreCompared() throws Exception {
        String before = json(BEFORE);
        String after = json(AFTER);

        Result result = compare(before, after + " ".repeat(MAX - bytes(before) - bytes(after)));

        assertEquals(NexusCli.EXIT_SUCCESS, result.exitCode(), result.stderr());
    }

    /** Le second fichier n'est pas du JSON : l'erreur porte sur la borne, donc rien n'a été désérialisé. */
    @Test
    void twoFilesBeyondTheBoundAreRefusedBeforeAnyDeserialization() throws Exception {
        String before = json(BEFORE);

        Result result = compare(before, "x".repeat(MAX + 1 - bytes(before)));

        assertUsageError("before et after dépassent ensemble 1048576 octets", result);
        assertUsageError("before et after dépassent ensemble 1048576 octets", compare("x".repeat(3 * MAX), before));
        assertUsageError("before et after dépassent ensemble 1048576 octets", compare("x".repeat(MAX), before));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTF-16LE", "UTF-16BE", "UTF-8"})
    void aFileWithAByteOrderMarkIsRead(String charset) throws Exception {
        Path before = temporary.resolve("before.json");
        Files.write(before, ("\uFEFF" + json(BEFORE)).getBytes(Charset.forName(charset)));

        Result result = run(before, file("after", json(AFTER)), "--json");

        assertEquals(NexusCli.EXIT_SUCCESS, result.exitCode(), result.stderr());
    }

    @Test
    void aFileThatIsNotJsonIsRefusedWithoutBeingRepeated() throws Exception {
        String valid = json(AFTER);
        for (String invalid : List.of("FAKE1", "", "{\"FAKE1\":", valid + "FAKE1", valid + valid,
                "[".repeat(5000) + "\"FAKE1\"")) {
            assertUsageError("after n'est pas un document JSON valide", compare(valid, invalid));
        }
        Path binary = temporary.resolve("binary.json");
        Files.write(binary, new byte[]{'"', (byte) 0xE9, '"'});
        assertUsageError("before doit être en UTF-8, ou en UTF-16 avec une marque d'ordre",
                run(binary, file("after", valid), "--json"));
    }

    @Test
    void aNumberOutOfRangeIsRefusedAndTheLastDuplicateKeyWins() throws Exception {
        String valid = json(BEFORE);

        assertUsageError("after : items.score n'a pas le type du contrat ou dépasse sa borne",
                compare(valid, valid.replace("\"score\":0.5", "\"score\":1e400")));
        assertUsageError("after : items.endLine n'a pas le type du contrat ou dépasse sa borne",
                compare(valid, valid.replace("\"endLine\":20", "\"endLine\":2147483648")));
        Result duplicate = compare(valid, valid.replace("\"endLine\":20", "\"endLine\":\"FAKE1\",\"endLine\":20"));
        assertFalse(JSON.readTree(duplicate.stdout()).path("changed").asBoolean(true));
    }

    @Test
    void anInvalidDocumentGivesTheFieldAndNeverItsValue() throws Exception {
        assertUsageError("before : items.score n'a pas le type du contrat ou dépasse sa borne", compare(
                json(context(with(item("a.md", null, 1, 2, "a"), item -> item.put("score", "FAKE1")))), json(AFTER)));
        assertUsageError("after : items.path doit être un chemin relatif au projet", compare(
                json(BEFORE), json(context(item("/home/user/FAKE1.java", null, 1, 2, "a")))));
    }

    @Test
    void aSearchOutputIsAUsageErrorWithoutPartialResult() throws Exception {
        assertUsageError("after : items est obligatoire", compare(json(BEFORE),
                "{\"command\":\"search\",\"project\":{\"id\":\"FAKE1\"},\"query\":\"x\",\"results\":[]}"));
    }

    @Test
    void theArgumentsAreChecked() throws Exception {
        String usage = "Usage : nexus context-compare <avant.json> <après.json> [--json]";
        assertUsageError(usage, execute("context-compare", "--json"));
        assertUsageError(usage, execute("context-compare", "a.json", "--json"));
        assertUsageError(usage, execute("context-compare", "a.json", "b.json", "c.json", "--json"));
        assertUsageError(usage, execute("context-compare", "--explain", "b.json", "--json"));
        assertUsageError("Chemin du document before invalide", execute("context-compare", "a\0b", "b.json", "--json"));
    }

    @Test
    void anUnreadableFileIsARuntimeErrorWithoutItsPath() throws Exception {
        Path valid = file("valid", json(BEFORE));

        Result missing = run(valid, temporary.resolve("absent.json"), "--json");
        Result directory = run(temporary, valid, "--json");

        assertEquals(NexusCli.EXIT_RUNTIME_ERROR, missing.exitCode());
        assertTrue(missing.stderr().contains("Document after introuvable"), missing.stderr());
        assertEquals(NexusCli.EXIT_RUNTIME_ERROR, directory.exitCode());
        assertTrue(directory.stderr().contains("Document before illisible"), directory.stderr());
        for (Result result : List.of(missing, directory)) {
            assertFalse(result.stderr().contains(temporary.getFileName().toString()), result.stderr());
        }
    }

    @Test
    void aSymbolicLinkIsRefused() throws Exception {
        Path valid = file("valid", json(BEFORE));
        Path link = temporary.resolve("link.json");
        SymbolicLinks.createOrSkip(link, valid);

        Result result = run(link, valid, "--json");

        assertEquals(NexusCli.EXIT_RUNTIME_ERROR, result.exitCode());
        assertTrue(result.stderr().contains("Document before illisible"), result.stderr());
    }

    /** Une valeur invalide de la posture arrête la commande : l'environnement est donc lu avant les fichiers. */
    @Test
    void theSecurityPostureOfTheEnvironmentIsAppliedBeforeReading() throws Exception {
        Path valid = file("valid", json(BEFORE));

        Result invalid = runProcess("peut-être", valid);
        Result strict = runProcess("true", valid);

        assertEquals(NexusCli.EXIT_RUNTIME_ERROR, invalid.exitCode(), invalid.stderr());
        assertTrue(invalid.stderr().contains("NEXUS_REQUIRE_STRICT_PATH_IO"), invalid.stderr());
        boolean strictIoAvailable;
        try (var directory = Files.newDirectoryStream(temporary)) {
            strictIoAvailable = directory instanceof java.nio.file.SecureDirectoryStream<?>;
        }
        assertEquals(strictIoAvailable ? NexusCli.EXIT_SUCCESS : NexusCli.EXIT_RUNTIME_ERROR, strict.exitCode(),
                strict.stderr());
    }

    private Result runProcess(String strictPathIo, Path document) throws Exception {
        String executable = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-Dnexus.home=" + home, "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                "-cp", System.getProperty("java.class.path"), NexusCli.class.getName(),
                "context-compare", document.toString(), document.toString(), "--json");
        builder.environment().put("NEXUS_REQUIRE_STRICT_PATH_IO", strictPathIo);
        Path stdout = Files.createTempFile(temporary, "stdout", "");
        Path stderr = Files.createTempFile(temporary, "stderr", "");
        Process process = builder.redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "la CLI ne s'est pas arrêtée");
        } finally {
            process.destroyForcibly();
        }
        return new Result(process.exitValue(), Files.readString(stdout), Files.readString(stderr));
    }

    private Result compare(String before, String after) throws Exception {
        return run(file("before", before), file("after", after), "--json");
    }

    private static Result run(Path before, Path after, String... options) {
        String[] arguments = java.util.stream.Stream.concat(
                java.util.stream.Stream.of("context-compare", before.toString(), after.toString()),
                java.util.Arrays.stream(options)).toArray(String[]::new);
        return execute(arguments);
    }

    private static Result execute(String... arguments) {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            int exitCode = NexusCli.execute(arguments, new ByteArrayInputStream(new byte[0]), out, err);
            return new Result(exitCode, stdout.toString(StandardCharsets.UTF_8), stderr.toString(StandardCharsets.UTF_8));
        }
    }

    private Path file(String name, String content) throws Exception {
        return Files.writeString(temporary.resolve(name + ".json"), content);
    }

    private static int bytes(String content) {
        return content.getBytes(StandardCharsets.UTF_8).length;
    }

    private static void assertUsageError(String message, Result result) throws Exception {
        assertEquals(NexusCli.EXIT_USAGE_ERROR, result.exitCode(), result.stderr());
        assertEquals(message, JSON.readTree(result.stderr()).path("message").asText());
        assertTrue(result.stdout().isEmpty(), result.stdout());
        assertFalse(result.stderr().contains("FAKE1"), result.stderr());
    }

    private record Result(int exitCode, String stdout, String stderr) {
    }
}
