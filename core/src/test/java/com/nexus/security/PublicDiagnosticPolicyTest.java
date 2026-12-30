package com.nexus.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class PublicDiagnosticPolicyTest {
    @TempDir Path root;

    @Test
    void causeMessageKeepsTheMessageOrFallsBackToTheSimpleClassName() {
        assertEquals("échec", PublicDiagnosticPolicy.causeMessage(new IllegalStateException("échec")));
        assertEquals("IllegalStateException", PublicDiagnosticPolicy.causeMessage(new IllegalStateException()));
        assertEquals("IllegalStateException", PublicDiagnosticPolicy.causeMessage(new IllegalStateException("  ")));
    }



    @Test
    void knownRootPrefixMustNotExposeSiblingWithWhitespaceOrTraversal() {
        var policy = new PublicDiagnosticPolicy(List.of(root));
        assertEquals("[INTERNAL_PATH]", policy.text(root + " Secret/cache/file.txt"));
        if (root.getFileSystem().getSeparator().equals("/")) {
            assertEquals("[INTERNAL_PATH]", policy.text(root + "\\Secret/cache/file.txt"));
        }
        assertEquals("[INTERNAL_PATH]", policy.text(root + "/../private/file.txt"));
        assertEquals("[INTERNAL_PATH]", policy.text("failure:/tmp/Build Secret/cache"));
    }

    @Test
    void hidesEntireUnknownPathsIncludingWhitespaceAndEveryPunctuationBoundary() {
        var policy = PublicDiagnosticPolicy.internal();
        for (String path : List.of("/home/alice/My Project/src/App.java", "/tmp/Build Secret/cache/file.txt",
                "/var/lib/nexus/private data/index", "C:\\Users\\Alice Smith\\Nexus Project\\src\\App.java",
                "D:\\Private Build\\cache\\data.bin", "\\\\server\\Private Share\\Nexus Project\\file.java",
                "file:///home/alice/My%20Project/src/App.java", "file:///C:/Users/Alice%20Smith/Nexus/file.java",
                "/tmp/Build (Secret)/cache", "/tmp/Build,Secret/cache", "/tmp/Build' Secret/cache")) {
            for (String wrapper : List.of("(%s)", "[%s]", "\"%s\"", "'%s'", "%s:", "%s,", "%s;", "failed: %s")) {
                assertEquals("[INTERNAL_PATH]", policy.text(wrapper.formatted(path)), wrapper.formatted(path));
            }
        }
        assertEquals("src/My Project/App.java", policy.text("src/My Project/App.java"));
        assertEquals("a\\b.java", policy.text("a\\b.java"));
    }

    @Test
    void structuredDiagnosticSeparatesRepositoryPathFromInternalCause() {
        var policy = new PublicDiagnosticPolicy(List.of(root));
        String safe = policy.render(new PublicDiagnosticPolicy.Diagnostic("READ_REFUSED", "Lecture refusée",
                root.resolve("src/App.java"), "IO"), root);
        assertTrue(safe.contains("src/App.java"));
        assertFalse(safe.contains(root.toString()));
        assertTrue(policy.render(new PublicDiagnosticPolicy.Diagnostic("READ_REFUSED", "Lecture refusée",
                root.resolveSibling("private"), "IO"), root).contains("[INTERNAL_PATH]"));
    }

    @Test
    void projectsBothSeparatorsAndRedactsForeignPathsAndSecrets() {
        var policy = new PublicDiagnosticPolicy(List.of(root));
        String file = root.resolve("src/App.java").toString();
        for (String path : List.of(file, file.replace('\\', '/'))) {
            String safe = policy.text("Absent : " + path + " (password=12345678)");
            assertFalse(safe.contains(root.toString()));
            assertTrue(safe.contains("src"));
            assertFalse(safe.contains("12345678"));
        }
        String safe = policy.text("/home/alice/project/file C:\\Users\\alice\\secret \\\\internal\\share\\private /tmp/cache");
        for (String forbidden : List.of("/home/", "C:\\Users", "\\\\internal", "/tmp/")) {
            assertFalse(safe.contains(forbidden), safe);
        }
        assertEquals("src/App.java", policy.text("src/App.java"));
        assertEquals("./src/App.java", policy.text("./src/App.java"));
        assertEquals("[INTERNAL_PATH]", policy.text("file:///tmp/internal/cache"));
        assertEquals("[INTERNAL_PATH]", policy.text("file:///C:/Users/internal/cache"));
    }

    @Test
    void rejectsOversizedText() {
        var policy = PublicDiagnosticPolicy.internal();
        assertEquals(1_048_576, policy.text("x".repeat(1_048_576)).length());
        assertThrows(IllegalStateException.class, () -> policy.text("x".repeat(1_048_577)));
    }

    @Test
    void filtersTheKeysOfAMapInTheirOrderAndKeepsItsValues() {
        var policy = new PublicDiagnosticPolicy(List.of(root));

        SortedMap<String, Integer> safe = policy.keys(Map.of("zeta", 1, root.resolve("alpha").toString(), 2));

        assertEquals(List.of("./alpha", "zeta"), List.copyOf(safe.keySet()));
        assertEquals(List.of(2, 1), List.copyOf(safe.values()));
        assertThrows(UnsupportedOperationException.class, () -> safe.put("other", 3));
        assertEquals(Map.of(), policy.keys(Map.of()));
    }

    @Test
    void refusesTwoKeysThatTheFilterMakesEqual() {
        var policy = new PublicDiagnosticPolicy(List.of(root));
        Map<String, Integer> values = Map.of(root.resolve("alpha").toString(), 1, "./alpha", 2);

        assertThrows(IllegalStateException.class, () -> policy.keys(values));
    }

    @Test
    void boundsTheNumberOfKeysAndTexts() {
        var policy = PublicDiagnosticPolicy.internal();
        Map<String, Integer> values = new HashMap<>();
        IntStream.range(0, 100_000).forEach(number -> values.put("k" + number, number));
        assertEquals(100_000, policy.keys(values).size());
        assertEquals(100_000, policy.texts(List.copyOf(values.keySet())).size());

        values.put("k100000", 0);
        assertThrows(IllegalStateException.class, () -> policy.keys(values));
        assertThrows(IllegalStateException.class, () -> policy.texts(List.copyOf(values.keySet())));
    }
}
