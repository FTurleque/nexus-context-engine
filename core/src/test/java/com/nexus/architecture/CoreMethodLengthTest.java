package com.nexus.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Longueur des méthodes du code de production du cœur (AUD-QUA-03).
 *
 * <p>Toute méthode ou tout constructeur de {@code core/src/main/java} qui atteint
 * {@value #MAX_LINES} lignes (seuil du critère de sortie du sprint 7 de l'audit du 16/11/2026) doit
 * figurer dans la baseline {@code long-methods.txt}, avec sa longueur exacte. Cette baseline ne peut que
 * décroître : une entrée sous {@value #MAX_LINES} lignes, ou dont la longueur mesurée diffère de la longueur
 * enregistrée, fait échouer le test.
 * La mesure est celle de {@link JavaMemberReader}.</p>
 */
class CoreMethodLengthTest {

    static final int MAX_LINES = 80;

    /** Taille maximale de la baseline : elle ne peut que décroître, jamais croître. */
    static final int MAX_BASELINE_SIZE = 0;

    private static final Path CORE_SOURCES = Path.of("core", "src", "main", "java");
    private static final String LONG_METHOD_BASELINE = "/architecture/long-methods.txt";
    private static final String RULE = "methodes-longues";

    @TempDir
    Path fixture;

    @Test
    void methodsUnderEightyLinesOrInBaseline() throws IOException {
        List<String> violations = longMethodViolations(measure(CORE_SOURCES), readBaseline(), true);
        assertTrue(violations.isEmpty(), () -> violations.size() + " violation(s) :\n" + String.join("\n", violations));
    }

    @Test
    void longMethodBaselineHasNoStaleEntry() throws IOException {
        List<String> violations = longMethodViolations(measure(CORE_SOURCES), readBaseline(), false);
        assertTrue(violations.isEmpty(), () -> violations.size() + " violation(s) :\n" + String.join("\n", violations));
    }

    @Test
    void sprintSevenTargetsAreUnderTheLimitAndOutOfTheBaseline() throws IOException {
        SortedMap<String, Integer> measured = measure(CORE_SOURCES);
        SortedMap<String, Integer> baseline = readBaseline();
        for (String member : List.of(
                "com.nexus.context.source.git.LocalGitContextSourceProvider#discover(",
                "com.nexus.ranking.SemanticHybridContextRanker#rank(",
                "com.nexus.index.scip.ScipSnapshotMapper#importDocument(")) {
            assertTrue(measured.keySet().stream().noneMatch(key -> key.startsWith(member)),
                    () -> member + " atteint " + MAX_LINES + " lignes ou plus");
            assertTrue(baseline.keySet().stream().noneMatch(entry -> entry.startsWith(member)),
                    () -> member + " ne doit pas figurer dans la baseline");
        }
    }

    @Test
    void theProjectScanIsUnderTheLimitAndOutOfTheBaseline() throws IOException {
        List<String> members = new ArrayList<>(measure(CORE_SOURCES).keySet());
        members.addAll(readBaseline().keySet());
        assertEquals(List.of(), members.stream()
                .filter(member -> member.startsWith("com.nexus.index.scan.ProjectScan")).toList());
    }

    @Test
    void baselineNeverGrowsBeyondItsMaximumSize() throws IOException {
        List<String> violations = baselineGrowthViolations(baselineLines().size());
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }

    @Test
    void aBaselineLargerThanItsMaximumFailsAndNamesItsSize() {
        assertEquals(List.of("[" + RULE + "] la baseline compte " + (MAX_BASELINE_SIZE + 1) + " entrées, plus que "
                        + MAX_BASELINE_SIZE + " : elle ne peut que décroître"),
                baselineGrowthViolations(MAX_BASELINE_SIZE + 1));
        assertTrue(baselineGrowthViolations(MAX_BASELINE_SIZE).isEmpty());
        assertTrue(baselineGrowthViolations(0).isEmpty());
    }

    @Test
    void baselineIsSortedAndFreeOfDuplicates() throws IOException {
        List<String> entries = baselineLines();
        assertEquals(new ArrayList<>(new TreeSet<>(entries)), entries, "La baseline doit être triée, sans doublon");
    }

    @Test
    void aMethodOfEightyLinesOutsideTheBaselineFailsAndNamesTheMemberAndItsLength() throws IOException {
        write("com/nexus/demo/Wide.java", classWithMethodOf(MAX_LINES));

        assertEquals(List.of("[" + RULE + "] com.nexus.demo.Wide#run() : " + MAX_LINES
                        + " lignes (seuil " + MAX_LINES + ")"),
                longMethodViolations(measure(fixture), new TreeMap<>(), true));
    }

    @Test
    void aMethodOfSeventyNineLinesIsAccepted() throws IOException {
        write("com/nexus/demo/Narrow.java", classWithMethodOf(MAX_LINES - 1));

        assertEquals(List.of(), longMethodViolations(measure(fixture), new TreeMap<>(), true));
    }

    @Test
    void aLongMethodListedInTheBaselineIsAccepted() throws IOException {
        write("com/nexus/demo/Wide.java", classWithMethodOf(MAX_LINES + 5));

        assertEquals(List.of(), longMethodViolations(measure(fixture),
                baselineOf("com.nexus.demo.Wide#run()", MAX_LINES + 5), true));
        assertEquals(List.of(), longMethodViolations(measure(fixture),
                baselineOf("com.nexus.demo.Wide#run()", MAX_LINES + 5), false));
    }

    @Test
    void aBaselineMethodThatGrowsFailsAndNamesBothLengths() throws IOException {
        write("com/nexus/demo/Wide.java", classWithMethodOf(MAX_LINES + 6));

        assertEquals(List.of("[" + RULE + "] com.nexus.demo.Wide#run() : " + (MAX_LINES + 6)
                        + " lignes, plus que les " + (MAX_LINES + 5) + " enregistrées"),
                longMethodViolations(measure(fixture), baselineOf("com.nexus.demo.Wide#run()", MAX_LINES + 5), false));
    }

    @Test
    void aBaselineMethodThatShrinksFailsAndAsksForItsNewLength() throws IOException {
        write("com/nexus/demo/Wide.java", classWithMethodOf(MAX_LINES + 4));

        assertEquals(List.of("[" + RULE + "] com.nexus.demo.Wide#run() n'a plus que " + (MAX_LINES + 4)
                        + " lignes : enregistrer " + (MAX_LINES + 4) + " au lieu de " + (MAX_LINES + 5)),
                longMethodViolations(measure(fixture), baselineOf("com.nexus.demo.Wide#run()", MAX_LINES + 5), false));
    }

    @Test
    void aSplitMethodLeavesAStaleBaselineEntryThatFails() throws IOException {
        write("com/nexus/demo/Narrow.java", classWithMethodOf(MAX_LINES - 1));

        assertEquals(List.of("[" + RULE + "] com.nexus.demo.Narrow#run() n'a plus " + MAX_LINES
                        + " lignes : retirer l'entrée de la baseline"),
                longMethodViolations(measure(fixture), baselineOf("com.nexus.demo.Narrow#run()", MAX_LINES), false));
    }

    @Test
    void theBodyOfALongRecordIsNotAMember() throws IOException {
        StringBuilder source = new StringBuilder("package com.nexus.demo;\n\nrecord Wide(\n");
        for (int index = 0; index < MAX_LINES + 20; index++) {
            source.append("        int field").append(index).append(index < MAX_LINES + 19 ? ",\n" : "\n");
        }
        source.append("    ) {\n    int first() {\n        return field0;\n    }\n}\n");
        write("com/nexus/demo/Wide.java", source.toString());

        assertEquals(List.of(), longMethodViolations(measure(fixture), new TreeMap<>(), true));
    }

    /** Membres de {@value #MAX_LINES} lignes ou plus sous {@code root}, avec leur longueur. */
    static SortedMap<String, Integer> measure(Path root) {
        SortedMap<String, Integer> longMembers = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path source : paths.filter(path -> path.getFileName().toString().endsWith(".java"))
                    .filter(Files::isRegularFile).sorted().toList()) {
                for (JavaMemberReader.Member member : JavaMemberReader.read(Files.readString(source,
                        StandardCharsets.UTF_8))) {
                    if (member.length() >= MAX_LINES) {
                        longMembers.merge(member.key(), member.length(), Math::max);
                    }
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return longMembers;
    }

    /**
     * Violations de la règle : un membre long hors baseline ({@code checkNew}), ou une entrée de
     * baseline qui n'est plus un membre long ou n'a plus la longueur enregistrée (sinon).
     */
    static List<String> longMethodViolations(SortedMap<String, Integer> measured,
                                             SortedMap<String, Integer> baseline,
                                             boolean checkNew) {
        List<String> violations = new ArrayList<>();
        if (checkNew) {
            measured.forEach((key, length) -> {
                if (!baseline.containsKey(key)) {
                    violations.add("[" + RULE + "] " + key + " : " + length + " lignes (seuil " + MAX_LINES + ")");
                }
            });
        } else {
            baseline.forEach((entry, recorded) -> {
                Integer length = measured.get(entry);
                if (length == null) {
                    violations.add("[" + RULE + "] " + entry + " n'a plus " + MAX_LINES
                            + " lignes : retirer l'entrée de la baseline");
                } else if (length > recorded) {
                    violations.add("[" + RULE + "] " + entry + " : " + length + " lignes, plus que les "
                            + recorded + " enregistrées");
                } else if (length < recorded) {
                    violations.add("[" + RULE + "] " + entry + " n'a plus que " + length + " lignes : enregistrer "
                            + length + " au lieu de " + recorded);
                }
            });
        }
        return violations;
    }

    static List<String> baselineGrowthViolations(int baselineSize) {
        if (baselineSize <= MAX_BASELINE_SIZE) {
            return List.of();
        }
        return List.of("[" + RULE + "] la baseline compte " + baselineSize + " entrées, plus que "
                + MAX_BASELINE_SIZE + " : elle ne peut que décroître");
    }

    private static String classWithMethodOf(int lines) {
        StringBuilder source = new StringBuilder("package com.nexus.demo;\n\npublic class ");
        source.append(lines >= MAX_LINES ? "Wide" : "Narrow").append(" {\n    void run() {\n");
        for (int index = 0; index < lines - 2; index++) {
            source.append("        int value").append(index).append(" = ").append(index).append(";\n");
        }
        source.append("    }\n}\n");
        return source.toString();
    }

    private void write(String relative, String content) throws IOException {
        Path file = fixture.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static SortedMap<String, Integer> baselineOf(String member, int length) {
        return new TreeMap<>(Map.of(member, length));
    }

    /** Membre et longueur enregistrée, séparés par une espace. */
    private static SortedMap<String, Integer> readBaseline() throws IOException {
        SortedMap<String, Integer> baseline = new TreeMap<>();
        for (String line : baselineLines()) {
            int separator = line.lastIndexOf(' ');
            assertTrue(separator > 0, () -> "Longueur absente de la baseline : " + line);
            baseline.put(line.substring(0, separator), Integer.valueOf(line.substring(separator + 1)));
        }
        return baseline;
    }

    /** Lignes utiles de la baseline : ni vides, ni commentaires {@code #}. */
    private static List<String> baselineLines() throws IOException {
        try (InputStream input = CoreMethodLengthTest.class.getResourceAsStream(LONG_METHOD_BASELINE)) {
            assertNotNull(input, "Baseline de méthodes longues introuvable : " + LONG_METHOD_BASELINE);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        }
    }
}
