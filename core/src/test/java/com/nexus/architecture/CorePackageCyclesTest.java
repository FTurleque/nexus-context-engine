package com.nexus.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Cycles du graphe des packages du cœur (ARCH-0076) : baseline vide et décroissante, calcul des
 * arêtes de cycle et lecture des sources par {@link JavaSourceGraph}. Séparé de
 * {@link CoreArchitectureTest} pour garder chaque classe de test sous 800 lignes.
 */
class CorePackageCyclesTest {

    private static final Path CORE_SOURCES = Path.of("core", "src", "main", "java");
    private static final String CYCLE_BASELINE = "/architecture/package-cycles.txt";

    private static JavaSourceGraph core;

    @TempDir
    Path fixture;

    @BeforeAll
    static void scanCoreSources() {
        assertTrue(Files.isDirectory(CORE_SOURCES), "Sources du cœur introuvables : " + CORE_SOURCES);
        core = JavaSourceGraph.scan(CORE_SOURCES, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);
    }

    @Test
    void packageCyclesMatchTheBaseline() throws IOException {
        assertNoViolation(CoreArchitectureRules.cycleBaseline(core.cycleEdges(), readCycleBaseline()));
    }

    @Test
    void cycleBaselineIsSorted() throws IOException {
        List<String> lines = baselineLines();
        assertEquals(List.copyOf(new TreeSet<>(lines)), lines,
                "La baseline " + CYCLE_BASELINE + " doit être triée, sans doublon");
    }

    @Test
    void newCycleEdgeFailsTheBaselineAndNamesThePackages() throws IOException {
        writeCycleFixture();

        List<String> violations = CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(),
                new TreeSet<>(List.of("com.nexus.a -> com.nexus.b")));

        assertEquals(List.of("[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.b -> com.nexus.a"),
                violations);
    }

    @Test
    void staleBaselineEntryFailsAndAsksForItsRemoval() throws IOException {
        writeSource("com/nexus/a/A.java", """
                package com.nexus.a;

                import com.nexus.b.B;

                class A {
                }
                """);
        writeSource("com/nexus/b/B.java", """
                package com.nexus.b;

                class B {
                }
                """);

        List<String> violations = CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(),
                new TreeSet<>(List.of("com.nexus.a -> com.nexus.b")));

        assertEquals(List.of("[cycles-baseline] l'arête com.nexus.a -> com.nexus.b n'appartient plus à un cycle :"
                + " retirer l'entrée de la baseline"), violations);
    }

    @Test
    void cycleEdgesKeepOnlyEdgesInsideAStronglyConnectedComponent() throws IOException {
        writeCycleFixture();
        writeSource("com/nexus/c/C.java", """
                package com.nexus.c;

                import com.nexus.a.A;

                class C {
                }
                """);

        assertEquals(new TreeSet<>(List.of("com.nexus.a -> com.nexus.b", "com.nexus.b -> com.nexus.a")),
                scanFixture().cycleEdges());
    }

    @Test
    void parserReadsStaticWildcardAndQualifiedNamesAndIgnoresCommentsAndStrings() {
        String source = """
                /* import org.apache.lucene.search.Ignored; */
                package com.nexus.ranking;

                // import java.sql.Connection;
                import static org.apache.lucene.util.Constants.JRE_IS_64BIT;
                import com.nexus.index . *;
                import java.util.List;

                /**
                 * Javadoc qui cite {@link org.apache.lucene.search.Query}.
                 */
                class Scorer {
                    String text = "import java.sql.Statement; org.sqlite.SQLiteConfig";
                    String block = \"""
                            org.apache.lucene.index.Term
                            \""";
                    char quote = '"';
                    Object value = java.sql.Types.VARCHAR;
                }
                """;

        JavaSourceGraph.SourceFile file = JavaSourceGraph.parse(Path.of("com", "nexus", "ranking", "Scorer.java"),
                source, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);

        assertEquals("com.nexus.ranking", file.packageName());
        assertEquals("com.nexus.ranking.Scorer", file.className());
        assertEquals(List.of("org.apache.lucene.util.Constants.JRE_IS_64BIT", "com.nexus.index.*", "java.util.List"),
                file.imports());
        assertEquals(List.of("java.sql.Types.VARCHAR"), file.qualifiedReferences());
    }

    private void writeCycleFixture() throws IOException {
        writeSource("com/nexus/a/A.java", """
                package com.nexus.a;

                import com.nexus.b.B;

                class A {
                }
                """);
        writeSource("com/nexus/b/B.java", """
                package com.nexus.b;

                import com.nexus.a.A;

                class B {
                }
                """);
    }

    private static SortedSet<String> readCycleBaseline() throws IOException {
        return new TreeSet<>(baselineLines());
    }

    /** Lignes utiles de la baseline : ni vides, ni commentaires {@code #}. */
    private static List<String> baselineLines() throws IOException {
        try (InputStream input = CorePackageCyclesTest.class.getResourceAsStream(CYCLE_BASELINE)) {
            assertNotNull(input, "Baseline de cycles introuvable : " + CYCLE_BASELINE);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        }
    }

    private void writeSource(String relativePath, String content) throws IOException {
        Path target = fixture.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private JavaSourceGraph scanFixture() {
        return JavaSourceGraph.scan(fixture, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);
    }

    private static void assertNoViolation(List<String> violations) {
        assertTrue(violations.isEmpty(), () -> violations.size() + " violation(s) :\n" + String.join("\n", violations));
    }
}
