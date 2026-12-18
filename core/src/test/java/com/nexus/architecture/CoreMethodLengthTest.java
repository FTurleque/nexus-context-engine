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
import java.util.SortedMap;
import java.util.SortedSet;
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
 * figurer dans la baseline {@code long-methods.txt}. Cette baseline ne peut que décroître : une
 * entrée qui ne désigne plus un membre de {@value #MAX_LINES} lignes ou plus fait échouer le test.
 * La mesure est celle de {@link JavaMemberReader}.</p>
 */
class CoreMethodLengthTest {

    static final int MAX_LINES = 80;

    /** Taille de la baseline au sprint 7 : elle ne peut que décroître, jamais croître. */
    static final int MAX_BASELINE_SIZE = 5;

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
        SortedSet<String> baseline = readBaseline();
        for (String member : List.of(
                "com.nexus.context.source.git.LocalGitContextSourceProvider#discover(",
                "com.nexus.ranking.SemanticHybridContextRanker#rank(",
                "com.nexus.index.scip.ScipSnapshotMapper#importDocument(")) {
            assertTrue(measured.keySet().stream().noneMatch(key -> key.startsWith(member)),
                    () -> member + " atteint " + MAX_LINES + " lignes ou plus");
            assertTrue(baseline.stream().noneMatch(entry -> entry.startsWith(member)),
                    () -> member + " ne doit pas figurer dans la baseline");
        }
    }

    @Test
    void baselineNeverGrowsBeyondItsSprintSevenSize() throws IOException {
        List<String> violations = baselineGrowthViolations(baselineLines().size());
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }

    @Test
    void aBaselineLargerThanTheSprintSevenOneFailsAndNamesItsSize() {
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
                longMethodViolations(measure(fixture), new TreeSet<>(), true));
    }

    @Test
    void aMethodOfSeventyNineLinesIsAccepted() throws IOException {
        write("com/nexus/demo/Narrow.java", classWithMethodOf(MAX_LINES - 1));

        assertEquals(List.of(), longMethodViolations(measure(fixture), new TreeSet<>(), true));
    }

    @Test
    void aLongMethodListedInTheBaselineIsAccepted() throws IOException {
        write("com/nexus/demo/Wide.java", classWithMethodOf(MAX_LINES + 5));

        assertEquals(List.of(), longMethodViolations(measure(fixture),
                new TreeSet<>(List.of("com.nexus.demo.Wide#run()")), true));
    }

    @Test
    void aSplitMethodLeavesAStaleBaselineEntryThatFails() throws IOException {
        write("com/nexus/demo/Narrow.java", classWithMethodOf(MAX_LINES - 1));

        assertEquals(List.of("[" + RULE + "] com.nexus.demo.Narrow#run() n'a plus " + MAX_LINES
                        + " lignes : retirer l'entrée de la baseline"),
                longMethodViolations(measure(fixture), new TreeSet<>(List.of("com.nexus.demo.Narrow#run()")), false));
    }

    @Test
    void theBodyOfALongRecordIsNotAMember() throws IOException {
        StringBuilder source = new StringBuilder("package com.nexus.demo;\n\nrecord Wide(\n");
        for (int index = 0; index < MAX_LINES + 20; index++) {
            source.append("        int field").append(index).append(index < MAX_LINES + 19 ? ",\n" : "\n");
        }
        source.append("    ) {\n    int first() {\n        return field0;\n    }\n}\n");
        write("com/nexus/demo/Wide.java", source.toString());

        assertEquals(List.of(), longMethodViolations(measure(fixture), new TreeSet<>(), true));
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
     * baseline qui n'est plus un membre long (sinon).
     */
    static List<String> longMethodViolations(SortedMap<String, Integer> measured, SortedSet<String> baseline,
                                             boolean checkNew) {
        List<String> violations = new ArrayList<>();
        if (checkNew) {
            measured.forEach((key, length) -> {
                if (!baseline.contains(key)) {
                    violations.add("[" + RULE + "] " + key + " : " + length + " lignes (seuil " + MAX_LINES + ")");
                }
            });
        } else {
            for (String entry : baseline) {
                if (!measured.containsKey(entry)) {
                    violations.add("[" + RULE + "] " + entry + " n'a plus " + MAX_LINES
                            + " lignes : retirer l'entrée de la baseline");
                }
            }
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

    private static SortedSet<String> readBaseline() throws IOException {
        return new TreeSet<>(baselineLines());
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
