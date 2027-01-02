package com.nexus.security.redaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Constats de la relecture de sécurité de la politique {@code secret-redaction-v15}. */
class SecretRedactionV15ReviewTest {

    private static String redact(String content) {
        return SensitiveContentRedactor.redact(content);
    }

    private static void assertHidden(String content) {
        String redacted = redact(content);
        assertFalse(redacted.contains("FAKE"), redacted);
        assertTrue(redacted.contains("[REDACTED]"), redacted);
    }

    private static long groupSteps(String content) {
        var groups = new SecretAssignmentScanner.GroupDepth(content);
        groups.openBefore(content.length());
        return groups.steps;
    }

    /** Doubler l'entrée double au plus le nombre de caractères examinés ; une lecture quadratique le quadruple. */
    @ParameterizedTest
    @ValueSource(strings = {"'\\'", "\"\\\"", "'\\\"", "'a ", "{ ' "})
    void groupDepthReadsEachCharacterABoundedNumberOfTimes(String unit) {
        long single = groupSteps(unit + unit.repeat(2_000));
        long twice = groupSteps(unit + unit.repeat(4_000));

        assertTrue(twice <= 2 * single + 64, single + " puis " + twice);
    }

    @ParameterizedTest
    @ValueSource(strings = {"--token,", "\"--token\",\"x\",", "- --token\n"})
    void listOptionsReadABoundedPrefixBehindEachOption(String unit) {
        long single = ListOptionSecretScanner.backwardSteps(unit.repeat(2_000));
        long twice = ListOptionSecretScanner.backwardSteps(unit.repeat(4_000));

        assertTrue(twice <= 2 * single + 4_096, single + " puis " + twice);
    }

    static Stream<String> ordinaryLongForms() {
        String routes = "  { path: '/items', method: 'GET' },\n".repeat(150);
        String guards = "  requireLogin,\n".repeat(320);
        String prose = "mot ".repeat(1_500);
        return Stream.of(
                "const auth = " + "[\n" + routes + "];\n",
                "const auth = " + "[\n" + guards + "];\n",
                "const auth = " + "[\n" + routes,
                "sed 's/token=[^\"]*//' f\n" + prose + "\"fin\"\n",
                "un `\"password\": [` cité en prose\n" + prose + "\nfin ]\n",
                "un `token: [` cité\n" + prose);
    }

    @ParameterizedTest
    @MethodSource("ordinaryLongForms")
    void aLongOrdinaryContentIsNotRefused(String content) {
        redact(content);
    }

    @ParameterizedTest
    @ValueSource(strings = {"password: [\"", "password = [\n  '", "password := []string{\""})
    void aLongListOfLiteralsIsStillRefused(String opening) {
        assertThrows(OversizedSecretException.class, () -> redact(opening + "F".repeat(4_100) + "\"]}"));
    }

    @Test
    void aBacktickLiteralAboveItsBoundIsStillRefused() {
        assertThrows(OversizedSecretException.class, () -> redact("password = `" + "F".repeat(4_097) + "`"));
    }

    /** Dossier qui contient {@code .git}, fichier d'un worktree compris. */
    private static Path repositoryRoot() {
        Path directory = Path.of("").toAbsolutePath();
        while (directory != null && !Files.exists(directory.resolve(".git"))) {
            directory = directory.getParent();
        }
        return Objects.requireNonNull(directory, "dépôt Git introuvable au-dessus du répertoire courant");
    }

    /** Aucun fichier Markdown ou Java du dépôt n'est refusé en entier. */
    @Test
    void noMarkdownOrJavaFileOfTheRepositoryIsRefused() throws IOException {
        Path repository = repositoryRoot();
        Set<String> skipped = Set.of(".git", "target", "worktrees", "node_modules");
        List<String> refused = new ArrayList<>();
        int[] read = {0};
        Files.walkFileTree(repository, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                return !directory.equals(repository) && skipped.contains(directory.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                String name = file.getFileName().toString();
                if (name.endsWith(".md") || name.endsWith(".java")) {
                    try {
                        read[0]++;
                        redact(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                    } catch (OversizedSecretException exception) {
                        refused.add(repository.relativize(file).toString());
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        assertTrue(read[0] > 500, "fichiers lus : " + read[0]);
        assertEquals(List.of(), refused.stream().sorted().toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "['--password', 'FAKEa''FAKEb']", "args:\n  - --password\n  - 'FAKEa''FAKEb'\n",
            "[\"--password\", b\"FAKEa,FAKEb\"]", "[\"--password\", rb'FAKEa]FAKEb']",
            "[\"--password\", \"FAKEa\"\"FAKEb\"]", "[--password, 'FAKEa''FAKEb', x]"})
    void anOptionElementIsMaskedWhole(String content) {
        assertHidden(content);
        assertEquals(redact(content), redact(redact(content)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "List.of(\"--password\",\"FAKE\")", "new String[]{\"--password\", \"FAKE\"}",
            "run([ \"x\" ], (\"--token\", 'FAKE'))"})
    void anOptionAfterAParenthesisOrABraceIsRead(String content) {
        assertHidden(content);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "parser.add_argument(\"--password\", help=\"mot de passe\")",
            "parser.add_argument(\"--password\", \"-p\")", "f({\"--password\", required})"})
    void anArgumentThatIsNoLiteralAfterAParenthesisStays(String content) {
        assertEquals(content, redact(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<secret:Value>FAKE</secret:Value>", "<credentials:Key>FAKE</credentials:Key>",
            "<token:Secret>FAKE</token:Secret>"})
    void aSensitivePrefixOfAnyOtherElementStaysMasked(String content) {
        assertHidden(content);
    }

    @Test
    void theNameElementOfANamespaceStays() {
        assertEquals("<token:Name>visible</token:Name>", redact("<token:Name>visible</token:Name>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://discord.com/api/v10/webhooks/1/FAKE", "https://discordapp.com/api/v9/webhooks/1/FAKE",
            "https:\\/\\/discord.com\\/api\\/v10\\/webhooks\\/1\\/FAKE"})
    void aVersionedDiscordWebhookIsMasked(String content) {
        assertHidden(content);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "password = [\n  /* l'un */ \"FAKEval1\"]", "passwords: [\n  hunter'2, FAKEval1 ]",
            "passwords = {\"bob\": \"FAKEval1\", \"eve\": \"FAKEval2\"}",
            "api_tokens: {\n  'a': 'FAKEval1',\n  'b': 'FAKEval2'\n}", "password string = `FAKEa`",
            "var password *string = \"FAKEa\"", "char password[16] = {\"FAKEa\", \"FAKEb\"};",
            "var passwords []string = []string{\"FAKEa\"}"})
    void aPartlyCoveredFormIsMaskedWhole(String content) {
        assertHidden(content);
    }

    @ParameterizedTest
    @ValueSource(strings = {"password: { type: String, required: true }"})
    void anObjectKeepsItsEarlierReading(String content) {
        assertFalse(redact(content).equals("password: [REDACTED]"), redact(content));
        assertTrue(redact(content).endsWith("}"), redact(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"token=[ # ", "token=[ //,", "passwords={ #,", "token=[/*,", "auth=[ # ", "auth=[/*,"})
    void overlongGroupsAreReadWithinABound(String unit) {
        String tail = "\n{" + "y".repeat(9_000);
        long single = SecretAssignmentScanner.groupReadSteps("x " + unit.repeat(2_000) + tail);
        long twice = SecretAssignmentScanner.groupReadSteps("x " + unit.repeat(4_000) + tail);

        assertTrue(twice <= 5 * single / 2, single + " puis " + twice);
    }

    static Stream<String> longListsHoldingALiteral() {
        String filler = "a, ".repeat(1_500);
        return Stream.of("b\"FAKE\"", "\"FAKE\".to_string()", "`FAKE`", "(\"a\", \"FAKE\")", "[\"a\", \"FAKE\"]",
                        "{ user: 'a', value: 'FAKE' }", "os.environ[\"FAKE\"]", "x, \"FAKE\"")
                .flatMap(first -> Stream.of("passwords", "api_tokens", "access_tokens", "auth_tokens", "password")
                        .map(name -> name + " = [" + first + ", " + filler + "]"));
    }

    @ParameterizedTest
    @MethodSource("longListsHoldingALiteral")
    void aLongListUnderASecretNameIsRefused(String content) {
        assertThrows(OversizedSecretException.class, () -> redact(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"passwords: [\n", "api_tokens: [", "auth = [b\"FAKE\", ", "auth = [(\"FAKE\"), ",
            "auth = [`FAKE`, ", "passwords = {\n" + "# c\n# c\n# c\n# c\n# c\n# c\n# c\n"})
    void aLongBareOrLiteralListIsRefused(String opening) {
        String content = opening + (opening.startsWith("passwords = {") ? "# c\n".repeat(1_100) + "\"" : "")
                + "FAKE,\n".repeat(900);

        assertThrows(OversizedSecretException.class, () -> redact(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"password\": [^a,FAKE]}", "password: [^FAKE]"})
    void aCaretListIsNotAPattern(String content) {
        assertHidden(content);
    }

    static Stream<String> curlCommandsBeyondTheLiteralBound() {
        String json = "curl -d '{\n \"a\": \"'\"$V0\"'\",\n \"b\": \"'\"$V1\"'\",\n \"c\": \"'\"$V2\"'\",\n"
                + " \"d\": \"'\"$V3\"'\"\n}' -u bob:FAKEpw1 x";
        String ansi = "curl" + " -F $'a=x\ny'".repeat(5) + " -u bob:FAKEpw1 x";
        String glued = "curl" + " -F'a=x\ny'".repeat(5) + " -u bob:FAKEpw1 x";
        String continued = "curl \\\n" + " x'a\nb'".repeat(5) + " -u bob:FAKEpw1 x";
        return Stream.of(json, ansi, glued, continued);
    }

    @ParameterizedTest
    @MethodSource("curlCommandsBeyondTheLiteralBound")
    void curlCredentialsBeyondTheLiteralBoundAreNeverPublished(String content) {
        try {
            String redacted = redact(content);
            assertFalse(redacted.contains("FAKEpw1"), redacted);
        } catch (OversizedSecretException refused) {
            // Le refus est l'issue attendue.
        }
    }

    /** Limite déclarée : le dictionnaire d'un nom au singulier n'est masqué que jusqu'à sa première virgule. */
    @Test
    void theDictionaryOfASingularNameIsADeclaredLimit() {
        assertTrue(redact("password = {\"bob\": \"FAKEval1\", \"eve\": \"FAKEval2\"}").contains("FAKEval2"));
    }
}
