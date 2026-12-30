package com.nexus.index.jdt;

import com.nexus.index.CodeIntelligenceSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Comportement complet d'une analyse JDT LS : échanges ordonnés, snapshot, plafonds. Les attentes sont
 * littérales et ne nomment aucun type interne du package : un découpage ne les modifie pas.
 */
class JdtAnalysisCharacterizationTest {

    private static final String API = "root:/src/Api.java";
    private static final String IMPL = "root:/src/Impl.java";

    private static final String API_SYMBOLS = """
            [{"name":"Api","kind":11,"range":%s,"selectionRange":%s,"children":[
              {"name":"run","detail":"() : void","kind":6,"range":%s,"selectionRange":%s}]}]
            """.formatted(range(1, 0, 3), range(1, 10, 1), range(2, 4, 2), range(2, 9, 2));
    /** La méthode précède le constructeur : le snapshot garde cet ordre, les requêtes suivent les lignes. */
    private static final String IMPL_SYMBOLS = """
            [{"name":"Impl","kind":5,"range":%s,"selectionRange":%s,"children":[
              {"name":"run","detail":"() : void","kind":6,"range":%s,"selectionRange":%s},
              {"name":"Impl","detail":"()","kind":9,"range":%s,"selectionRange":%s}]}]
            """.formatted(range(1, 0, 4), range(1, 6, 1), range(3, 4, 3), range(3, 16, 3),
            range(2, 4, 2), range(2, 4, 2));

    private static final String OPEN_API = "notify textDocument/didOpen {\"textDocument\":{\"uri\":\"" + API
            + "\",\"languageId\":\"java\",\"version\":1,\"text\":"
            + "\"package demo;\\ninterface Api {\\n    void run();\\n}\\n\"}}";
    private static final String OPEN_IMPL = "notify textDocument/didOpen {\"textDocument\":{\"uri\":\"" + IMPL
            + "\",\"languageId\":\"java\",\"version\":1,\"text\":"
            + "\"package demo;\\nclass Impl implements Api {\\n    Impl() {}\\n"
            + "    public void run() { new Impl(); }\\n}\\n\"}}";

    @TempDir
    Path temporaryDirectory;

    private final List<String> journal = new ArrayList<>();
    private Path project;

    @BeforeEach
    void writeProject() throws IOException {
        project = Files.createDirectories(temporaryDirectory.resolve("project"));
        write("src/Impl.java",
                "package demo;\nclass Impl implements Api {\n    Impl() {}\n    public void run() { new Impl(); }\n}\n");
        write("src/Api.java", "package demo;\ninterface Api {\n    void run();\n}\n");
        write("README.md", "# demo\n");
    }

    @Test
    void anAnalysisSendsTheseExchangesInThisOrder() throws Exception {
        analyze(responses(), 10, 10);

        assertEquals(lines(
                "open root:/",
                "initialize",
                OPEN_API,
                "request textDocument/documentSymbol " + document(API),
                OPEN_IMPL,
                "request textDocument/documentSymbol " + document(IMPL),
                "request textDocument/references " + references(API, 1, 10),
                "request textDocument/implementation " + position(API, 1, 10),
                "request textDocument/prepareTypeHierarchy " + position(API, 1, 10),
                "request typeHierarchy/supertypes " + item("Api", 11, API, 1),
                "request typeHierarchy/subtypes " + item("Api", 11, API, 1),
                "request textDocument/references " + references(API, 2, 9),
                "request textDocument/implementation " + position(API, 2, 9),
                "request textDocument/prepareCallHierarchy " + position(API, 2, 9),
                "request callHierarchy/outgoingCalls " + item("run", 6, API, 2),
                "request callHierarchy/incomingCalls " + item("run", 6, API, 2),
                "request textDocument/references " + references(IMPL, 1, 6),
                "request textDocument/implementation " + position(IMPL, 1, 6),
                "request textDocument/prepareTypeHierarchy " + position(IMPL, 1, 6),
                "request typeHierarchy/supertypes " + item("Impl", 5, IMPL, 1),
                "request typeHierarchy/subtypes " + item("Impl", 5, IMPL, 1),
                "request textDocument/references " + references(IMPL, 2, 4),
                "request textDocument/prepareCallHierarchy " + position(IMPL, 2, 4),
                "request callHierarchy/outgoingCalls " + item("Impl", 9, IMPL, 2),
                "request callHierarchy/incomingCalls " + item("Impl", 9, IMPL, 2),
                "request textDocument/references " + references(IMPL, 3, 16),
                "request textDocument/implementation " + position(IMPL, 3, 16),
                "request textDocument/prepareCallHierarchy " + position(IMPL, 3, 16),
                "request callHierarchy/outgoingCalls " + item("run", 6, IMPL, 3),
                "request callHierarchy/incomingCalls " + item("run", 6, IMPL, 3),
                "notify textDocument/didClose " + document(API),
                "notify textDocument/didClose " + document(IMPL),
                "close"), String.join("\n", journal));
    }

    @Test
    void anAnalysisReturnsThisCompleteSnapshot() throws Exception {
        assertEquals(lines(
                "provider jdtls",
                "symbol src/Api.java INTERFACE Api demo.Api [Api] 2-4 jdtls",
                "symbol src/Api.java METHOD run demo.Api#run () : void [run () : void] 3-3 jdtls",
                "symbol src/Impl.java CLASS Impl demo.Impl [Impl] 2-5 jdtls",
                "symbol src/Impl.java METHOD run demo.Impl#run () : void [run () : void] 4-4 jdtls",
                "symbol src/Impl.java CONSTRUCTOR Impl demo.Impl#Impl () [Impl ()] 3-3 jdtls",
                "relation src/Impl.java REFERENCES demo.Impl -> demo.Api 1.0 jdtls",
                "relation src/Impl.java IMPLEMENTS demo.Impl -> demo.Api 1.0 jdtls",
                "relation src/Impl.java IMPLEMENTS demo.Impl#run () : void -> demo.Api#run () : void 1.0 jdtls",
                "relation src/Impl.java EXTENDS demo.Impl -> src/Api.java#Missing 1.0 jdtls",
                "relation src/Api.java REFERENCES src/Api.java:1 -> demo.Impl#Impl () 1.0 jdtls",
                "relation src/Impl.java CALLS demo.Impl#run () : void -> demo.Impl#Impl () 1.0 jdtls"),
                describe(analyze(responses(), 10, 10)));
    }

    @Test
    void onlyTheFirstSymbolsByPathAndLineAreQueried() throws Exception {
        CodeIntelligenceSnapshot snapshot = analyze(responses(), 4, 10);

        assertEquals(5, snapshot.symbols().size());
        assertEquals(List.of(
                references(API, 1, 10), references(API, 2, 9), references(IMPL, 1, 6), references(IMPL, 2, 4)),
                journal.stream().filter(line -> line.startsWith("request textDocument/references "))
                        .map(line -> line.substring("request textDocument/references ".length())).toList());
    }

    /** Sur une même ligne, le nom qualifié départage : la borne garde le même symbole à chaque analyse. */
    @Test
    void theQueryLimitSeparatesTwoSymbolsOfTheSameLineByQualifiedName() throws Exception {
        Files.delete(project.resolve("src/Impl.java"));
        String symbol = "{\"name\":\"%s\",\"kind\":5,\"range\":" + range(1, 0, 1)
                + ",\"selectionRange\":" + range(1, 7, 1) + "}";
        Map<String, String> twoOnOneLine = Map.of("textDocument/documentSymbol " + document(API),
                list(symbol.formatted("Zeta"), symbol.formatted("Alpha")),
                "textDocument/references " + references(API, 1, 7), list(location(API, 3)));

        CodeIntelligenceSnapshot snapshot = analyze(twoOnOneLine, 1, 10);

        assertEquals(2, snapshot.symbols().size());
        assertEquals(List.of("demo.Alpha"),
                snapshot.relations().stream().map(indexed -> indexed.relation().target()).toList());
    }

    @Test
    void theExactSymbolLimitIsAccepted() throws Exception {
        assertEquals(5, analyze(responses(), 10, 5).symbols().size());
    }

    @Test
    void aFileBeyondTheSymbolLimitStopsTheAnalysisAndClosesTheSession() {
        IOException failure = assertThrows(IOException.class, () -> analyze(responses(), 10, 4));

        assertEquals("JDT LS dépasse la limite de snapshot de 4 symboles", failure.getMessage());
        assertEquals(lines(
                "open root:/",
                "initialize",
                OPEN_API,
                "request textDocument/documentSymbol " + document(API),
                OPEN_IMPL,
                "request textDocument/documentSymbol " + document(IMPL),
                "close"), String.join("\n", journal));
    }

    @Test
    void aLimitReachedBeforeTheNextFileStopsWithoutOpeningIt() {
        IOException failure = assertThrows(IOException.class, () -> analyze(responses(), 10, 2));

        assertEquals("JDT LS dépasse la limite de snapshot de 2 symboles", failure.getMessage());
        assertEquals(lines(
                "open root:/",
                "initialize",
                OPEN_API,
                "request textDocument/documentSymbol " + document(API),
                "close"), String.join("\n", journal));
    }

    @Test
    void aProjectWithoutJavaFileOpensNoSession() throws Exception {
        Files.delete(project.resolve("src/Api.java"));
        Files.delete(project.resolve("src/Impl.java"));

        assertEquals("provider jdtls", describe(analyze(responses(), 10, 10)));
        assertEquals(List.of(), journal);
    }

    private CodeIntelligenceSnapshot analyze(
            Map<String, String> responses, int maxQueriedSymbols, int maxSnapshotSymbols) throws IOException {
        return JdtProviders.analyzeRecorded(project, responses, journal, maxQueriedSymbols, maxSnapshotSymbols);
    }

    /** Réponses du serveur ; toute autre requête rend une liste vide. */
    private static Map<String, String> responses() {
        String api = hierarchyItem("Api", 11, API, 1);
        String apiRun = hierarchyItem("run", 6, API, 2);
        String impl = hierarchyItem("Impl", 5, IMPL, 1);
        String implConstructor = hierarchyItem("Impl", 9, IMPL, 2);
        String implRun = hierarchyItem("run", 6, IMPL, 3);
        return Map.ofEntries(
                Map.entry("textDocument/documentSymbol " + document(API), API_SYMBOLS),
                Map.entry("textDocument/documentSymbol " + document(IMPL), IMPL_SYMBOLS),
                Map.entry("textDocument/references " + references(API, 1, 10), list(location(IMPL, 1))),
                Map.entry("textDocument/implementation " + position(API, 1, 10), list(location(IMPL, 1))),
                Map.entry("textDocument/prepareTypeHierarchy " + position(API, 1, 10), list(api)),
                Map.entry("typeHierarchy/subtypes " + item("Api", 11, API, 1), list(impl)),
                Map.entry("textDocument/implementation " + position(API, 2, 9), list(location(IMPL, 3))),
                Map.entry("textDocument/prepareCallHierarchy " + position(API, 2, 9), list(apiRun)),
                Map.entry("textDocument/prepareTypeHierarchy " + position(IMPL, 1, 6), list(impl)),
                Map.entry("typeHierarchy/supertypes " + item("Impl", 5, IMPL, 1), list(
                        hierarchyItem("Object", 5, "jdt://contents/java.base/java/lang/Object.class", 1),
                        api,
                        hierarchyItem("Missing", 5, API, 9))),
                Map.entry("textDocument/references " + references(IMPL, 2, 4), list(location(API, 0))),
                Map.entry("textDocument/prepareCallHierarchy " + position(IMPL, 2, 4), list(implConstructor)),
                Map.entry("callHierarchy/incomingCalls " + item("Impl", 9, IMPL, 2),
                        list("{\"from\":" + implRun + "}")),
                Map.entry("textDocument/prepareCallHierarchy " + position(IMPL, 3, 16), list(implRun)),
                Map.entry("callHierarchy/outgoingCalls " + item("run", 6, IMPL, 3),
                        list("{\"to\":" + implConstructor + "}")));
    }

    private static String describe(CodeIntelligenceSnapshot snapshot) {
        Stream<String> symbols = snapshot.symbols().stream().map(indexed -> {
            var symbol = indexed.symbol();
            return "symbol " + indexed.relativePath() + " " + symbol.kind() + " " + symbol.name() + " "
                    + symbol.qualifiedName() + " [" + symbol.signature() + "] " + symbol.startLine() + "-"
                    + symbol.endLine() + " " + symbol.sourceProvider();
        });
        Stream<String> relations = snapshot.relations().stream().map(indexed -> {
            var relation = indexed.relation();
            return "relation " + indexed.relativePath() + " " + relation.kind() + " " + relation.source() + " -> "
                    + relation.target() + " " + relation.confidence() + " " + relation.sourceProvider();
        });
        return Stream.concat(Stream.of("provider " + snapshot.sourceProvider()), Stream.concat(symbols, relations))
                .collect(Collectors.joining("\n"));
    }

    private static String lines(String... lines) {
        return String.join("\n", lines);
    }

    private static String document(String uri) {
        return "{\"textDocument\":{\"uri\":\"" + uri + "\"}}";
    }

    private static String position(String uri, int line, int character) {
        return "{\"textDocument\":{\"uri\":\"" + uri + "\"},\"position\":" + point(line, character) + "}";
    }

    private static String references(String uri, int line, int character) {
        return "{\"textDocument\":{\"uri\":\"" + uri + "\"},\"position\":" + point(line, character)
                + ",\"context\":{\"includeDeclaration\":false}}";
    }

    private static String item(String name, int kind, String uri, int line) {
        return "{\"item\":" + hierarchyItem(name, kind, uri, line) + "}";
    }

    private static String hierarchyItem(String name, int kind, String uri, int line) {
        return "{\"name\":\"" + name + "\",\"kind\":" + kind + ",\"uri\":\"" + uri + "\",\"selectionRange\":"
                + range(line, 0, line) + "}";
    }

    private static String location(String uri, int line) {
        return "{\"uri\":\"" + uri + "\",\"range\":" + range(line, 0, line) + "}";
    }

    private static String list(String... elements) {
        return "[" + String.join(",", elements) + "]";
    }

    private static String range(int startLine, int startCharacter, int endLine) {
        return "{\"start\":" + point(startLine, startCharacter) + ",\"end\":" + point(endLine, startCharacter) + "}";
    }

    private static String point(int line, int character) {
        return "{\"line\":" + line + ",\"character\":" + character + "}";
    }

    private void write(String relativePath, String content) throws IOException {
        Path file = project.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
