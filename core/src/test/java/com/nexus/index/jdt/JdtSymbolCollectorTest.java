package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.ScannedFile;
import com.nexus.index.scan.ProjectScanners;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Collecte seule, sans fournisseur : la session factice rend deux types pour chacun des deux fichiers. */
class JdtSymbolCollectorTest {

    private static final String DID_OPEN = "notify textDocument/didOpen";
    private static final String DOCUMENT_SYMBOL = "request textDocument/documentSymbol";

    @TempDir
    Path temporaryDirectory;

    private final List<String> journal = new ArrayList<>();
    private List<ScannedFile> files;
    private JdtSession session;

    @BeforeEach
    void scanProject() throws IOException {
        Path root = temporaryDirectory.toRealPath();
        Files.writeString(root.resolve("A.java"), "package demo;\nclass A {}\nclass B {}\n");
        Files.writeString(root.resolve("C.java"), "class C {}\nclass D {}\n");
        files = ProjectScanners.withDefaults().scan(root).stream()
                .sorted(Comparator.comparing(ScannedFile::relativePath))
                .toList();
        session = new RecordingJdtSession(root.toUri().toString(), Map.of(
                document("A.java"), "[" + type("A", 1) + "," + type("B", 2) + "]",
                document("C.java"), "[" + type("C", 0) + "," + type("D", 1) + "]"), journal);
    }

    @Test
    void collectsExactlyTheSymbolLimit() throws Exception {
        var symbols = collector(4).collect(session, files);

        assertEquals(List.of("A.java demo.A", "A.java demo.B", "C.java C", "C.java D"),
                symbols.indexed().stream().map(JdtSymbolCollectorTest::describe).toList());
        assertEquals(List.of("A.java", "C.java"), List.copyOf(symbols.byPath().keySet()));
        assertEquals(List.of(DID_OPEN, DOCUMENT_SYMBOL, DID_OPEN, DOCUMENT_SYMBOL), methods());
    }

    @Test
    void refusesOneSymbolBeyondTheLimit() {
        JdtSymbolCollector collector = collector(3);

        IOException failure = assertThrows(IOException.class, () -> collector.collect(session, files));

        assertEquals("JDT LS dépasse la limite de snapshot de 3 symboles", failure.getMessage());
    }

    @Test
    void doesNotOpenAFileOnceTheLimitIsReached() {
        JdtSymbolCollector collector = collector(2);

        IOException failure = assertThrows(IOException.class, () -> collector.collect(session, files));

        assertEquals("JDT LS dépasse la limite de snapshot de 2 symboles", failure.getMessage());
        assertEquals(List.of(DID_OPEN, DOCUMENT_SYMBOL), methods());
    }

    @Test
    void closesTheOpenedDocumentsInOrder() throws Exception {
        JdtSymbolCollector collector = collector(4);
        var symbols = collector.collect(session, files);
        journal.clear();

        collector.closeDocuments(session, symbols);

        assertEquals(List.of(
                "notify textDocument/didClose {\"textDocument\":{\"uri\":\"root:/A.java\"}}",
                "notify textDocument/didClose {\"textDocument\":{\"uri\":\"root:/C.java\"}}"), journal);
    }

    /** Derrière une jonction interne, deux chemins ont le même fichier, donc la même URI. */
    @Test
    void aFileReachedByTwoPathsIsOpenedAndClosedOnce() throws Exception {
        ScannedFile file = files.getFirst();
        ScannedFile alias = new ScannedFile(
                file.absolutePath(), "link/A.java", file.language(), file.sizeBytes(), file.contentHash(),
                file.modifiedAt(), file.estimatedTokens(), file.category());
        JdtSymbolCollector collector = collector(4);

        var symbols = collector.collect(session, List.of(file, alias));
        collector.closeDocuments(session, symbols);

        assertEquals(List.of(DID_OPEN, DOCUMENT_SYMBOL, DOCUMENT_SYMBOL, "notify textDocument/didClose"), methods());
        assertEquals(List.of("A.java", "link/A.java"), List.copyOf(symbols.byPath().keySet()));
        assertEquals(4, symbols.indexed().size());
    }

    @Test
    void anEmptyFileListSendsNothing() throws Exception {
        var symbols = collector(1).collect(session, List.of());

        assertEquals(List.of(), symbols.indexed());
        assertEquals(List.of(), journal);
    }

    private static JdtSymbolCollector collector(int maxSymbols) {
        return new JdtSymbolCollector(new ObjectMapper(), new JdtSnapshotLimits(maxSymbols, 1));
    }

    private List<String> methods() {
        return journal.stream().map(line -> line.substring(0, line.indexOf(" {"))).toList();
    }

    private static String describe(IndexedSymbol indexed) {
        return indexed.relativePath() + " " + indexed.symbol().qualifiedName();
    }

    private static String document(String fileName) {
        return "textDocument/documentSymbol {\"textDocument\":{\"uri\":\"root:/" + fileName + "\"}}";
    }

    private static String type(String name, int line) {
        return "{\"name\":\"" + name + "\",\"kind\":5,\"range\":{\"start\":{\"line\":" + line
                + ",\"character\":0},\"end\":{\"line\":" + line + ",\"character\":10}}}";
    }
}
