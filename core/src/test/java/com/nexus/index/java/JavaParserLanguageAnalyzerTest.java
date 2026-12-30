package com.nexus.index.java;

import com.nexus.index.AnalysisLimits;
import com.nexus.index.AnalysisRefusedException;
import com.nexus.index.AnalysisResult;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolKind;
import com.nexus.index.SymbolRelation;
import com.nexus.testsupport.DeeplyNestedJava;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaParserLanguageAnalyzerTest {

    private static final String THREE_RELATIONS = """
            package com.acme.pay;
            import java.util.List;
            class CardGateway extends BaseGateway implements PaymentGateway {}
            """;

    @TempDir
    Path tempDir;

    @Test
    void extractsJavaTypesMethodsAndImports() throws IOException {
        Path source = tempDir.resolve("UploadService.java");
        Files.writeString(source, """
                package demo.upload;

                import java.util.List;

                public class UploadService {
                    public List<String> parsePdf() {
                        return List.of();
                    }
                }
                """);

        JavaParserLanguageAnalyzer analyzer = new JavaParserLanguageAnalyzer();
        AnalysisResult result = analyzer.analyze(tempDir, source);

        assertEquals("java", result.language());
        assertTrue(result.symbols().stream().anyMatch(symbol ->
                symbol.kind() == SymbolKind.CLASS && symbol.name().equals("UploadService")));
        assertTrue(result.symbols().stream().anyMatch(symbol ->
                symbol.kind() == SymbolKind.METHOD && symbol.name().equals("parsePdf")));
        assertTrue(result.relations().stream().anyMatch(relation ->
                relation.kind() == RelationKind.IMPORTS && relation.target().equals("java.util.List")));
    }

    @Test
    void parsesJava21TextBlocks() throws IOException {
        Path source = tempDir.resolve("ModernSyntax.java");
        String sourceCode = "package demo.modern;\n"
                + "public class ModernSyntax {\n"
                + "    private static final String TEMPLATE = \"\"\"\n"
                + "            hello from a text block\n"
                + "            \"\"\";\n"
                + "    public String template() { return TEMPLATE; }\n"
                + "}\n";
        Files.writeString(source, sourceCode);

        JavaParserLanguageAnalyzer analyzer = new JavaParserLanguageAnalyzer();
        AnalysisResult result = analyzer.analyze(tempDir, source);

        assertTrue(result.symbols().stream().anyMatch(symbol ->
                symbol.kind() == SymbolKind.CLASS && symbol.name().equals("ModernSyntax")));
        assertTrue(result.symbols().stream().anyMatch(symbol ->
                symbol.kind() == SymbolKind.METHOD && symbol.name().equals("template")));
    }

    @Test
    void rejectsRecoveredPartialAstWhenSyntaxIsInvalid() throws IOException {
        Path source = tempDir.resolve("Broken.java");
        Files.writeString(source, """
                package demo;
                class Broken {
                    void run( {
                }
                """);

        JavaParserLanguageAnalyzer analyzer = new JavaParserLanguageAnalyzer();

        assertThrows(IOException.class, () -> analyzer.analyze(tempDir, source));
    }

    @Test
    void refusalsCarryAReasonWithoutPath() {
        AnalysisLimits limits = new AnalysisLimits(1, 1);
        assertEquals("syntaxe Java 21 invalide, 1 problème(s)", refusal(limits, "class Job { void run( }\n"));
        assertEquals("plus de 1 symboles par fichier", refusal(limits, "class Job {} class Other {}\n"));
        assertEquals("plus de 1 relations par fichier",
                refusal(limits, "import java.util.List;\nimport java.util.Map;\nclass Job {}\n"));
    }

    @Test
    void acceptsSymbolsAndImportsAtTheConfiguredLimits() throws IOException {
        AnalysisResult result = analyze(new AnalysisLimits(1, 1), "import java.util.List;\nclass Job {}\n");

        assertEquals(1, result.symbols().size());
        assertEquals(1, result.relations().size());
    }

    @Test
    void anExhaustedStackIsARefusalOfTheFile() throws IOException {
        assertEquals("imbrication trop profonde pour l'analyseur Java",
                refusal(AnalysisLimits.defaults(), DeeplyNestedJava.source("Deep")));
        assertEquals(1, analyze(AnalysisLimits.defaults(), "class Job {}\n").symbols().size());
    }

    private String refusal(AnalysisLimits limits, String source) {
        return assertThrows(AnalysisRefusedException.class, () -> analyze(limits, source)).reason();
    }

    @Test
    void rejectsSymbolCardinalityAboveConfiguredLimit() throws IOException {
        Path source = tempDir.resolve("DenseSymbols.java");
        Files.writeString(source, """
                package demo;
                class DenseSymbols {
                    void first() {}
                    void second() {}
                }
                """);
        JavaParserLanguageAnalyzer analyzer = new JavaParserLanguageAnalyzer(new AnalysisLimits(2, 10));

        IOException failure = assertThrows(IOException.class, () -> analyzer.analyze(tempDir, source));

        assertTrue(failure.getMessage().contains("plus de 2 symboles"));
    }

    @Test
    void rejectsRelationCardinalityAboveConfiguredLimit() throws IOException {
        Path source = tempDir.resolve("DenseImports.java");
        Files.writeString(source, """
                package demo;
                import java.util.List;
                import java.util.Map;
                class DenseImports {}
                """);
        JavaParserLanguageAnalyzer analyzer = new JavaParserLanguageAnalyzer(new AnalysisLimits(10, 1));

        IOException failure = assertThrows(IOException.class, () -> analyzer.analyze(tempDir, source));

        assertTrue(failure.getMessage().contains("plus de 1 relations"));
    }

    @Test
    void anExplicitImportResolvesTheImplementedInterface() throws IOException {
        assertEquals(
                List.of("IMPLEMENTS com.acme.stripe.StripeGateway -> com.acme.pay.PaymentGateway"),
                supertypes("""
                        package com.acme.stripe;
                        import com.acme.pay.PaymentGateway;
                        class StripeGateway implements PaymentGateway {}
                        """));
    }

    @Test
    void anExplicitImportWinsOverAnOnDemandImport() throws IOException {
        assertEquals(
                List.of("EXTENDS com.acme.stripe.Refund -> com.acme.pay.Operation"),
                supertypes("""
                        package com.acme.stripe;
                        import com.acme.util.*;
                        import com.acme.pay.Operation;
                        class Refund extends Operation {}
                        """));
    }

    @Test
    void theFilePackageResolvesASupertypeThatIsNotImported() throws IOException {
        assertEquals(
                List.of("EXTENDS com.acme.pay.WireGateway -> com.acme.pay.BaseGateway"),
                supertypes("""
                        package com.acme.pay;
                        class WireGateway extends BaseGateway {}
                        """));
    }

    @Test
    void theDefaultPackageAddsNoPrefix() throws IOException {
        assertEquals(List.of("EXTENDS Job -> BaseJob"), supertypes("class Job extends BaseJob {}"));
    }

    @Test
    void anOnDemandImportLeavesTheSimpleNameUnresolved() throws IOException {
        assertEquals(
                List.of("IMPLEMENTS com.acme.batch.Job -> com.acme.api.Task"),
                supertypes("""
                        package com.acme.batch;
                        import com.acme.util.*;
                        class Job extends BaseJob implements com.acme.api.Task {}
                        """));
    }

    @Test
    void aStaticOnDemandImportAlsoLeavesTheSimpleNameUnresolved() throws IOException {
        assertEquals(
                List.of(),
                supertypes("""
                        package com.acme.batch;
                        import static com.acme.util.Jobs.*;
                        class Job extends BaseJob {}
                        """));
    }

    @Test
    void aNestedTypeIsResolvedThroughItsImportedOrLocalOwner() throws IOException {
        assertEquals(
                List.of(
                        "IMPLEMENTS com.acme.pay.Line -> java.util.Map.Entry",
                        "EXTENDS com.acme.pay.Total -> com.acme.pay.Report.Section"),
                supertypes("""
                        package com.acme.pay;
                        import java.util.Map;
                        class Line implements Map.Entry<String, String> {}
                        class Total extends Report.Section {}
                        """));
    }

    @Test
    void anInterfaceExtendsEachOfItsParents() throws IOException {
        assertEquals(
                List.of(
                        "EXTENDS com.acme.pay.Gateway -> com.acme.pay.Closeable",
                        "EXTENDS com.acme.pay.Gateway -> com.acme.pay.Named"),
                supertypes("""
                        package com.acme.pay;
                        interface Gateway extends Closeable, Named {}
                        """));
    }

    @Test
    void recordsAndEnumsImplementTheirInterfaces() throws IOException {
        assertEquals(
                List.of(
                        "IMPLEMENTS com.acme.pay.Amount -> com.acme.pay.Value",
                        "IMPLEMENTS com.acme.pay.Currency -> com.acme.pay.Value"),
                supertypes("""
                        package com.acme.pay;
                        record Amount(long cents) implements Value {}
                        enum Currency implements Value { EUR }
                        """));
    }

    @Test
    void typeArgumentsAreNotPartOfTheTarget() throws IOException {
        assertEquals(
                List.of("EXTENDS com.acme.pay.Orders -> com.acme.pay.Base"),
                supertypes("""
                        package com.acme.pay;
                        class Orders extends Base<Order> {}
                        """));
    }

    @Test
    void aNameThatDesignatesATypeDeclaredInsideTheFileIsNotAttributedToThePackage() throws IOException {
        assertEquals(
                List.of("EXTENDS com.acme.pay.Shapes -> com.acme.pay.Base"),
                supertypes("""
                        package com.acme.pay;
                        class Shapes extends Base {
                            static class Base {}
                            static class Circle extends Base {}
                            void run() {
                                class Local {}
                                class Derived extends Local {}
                            }
                        }
                        """));
    }

    @Test
    void acceptsImportsAndSupertypesUpToTheRelationLimit() throws IOException {
        AnalysisResult result = analyze(new AnalysisLimits(10, 3), THREE_RELATIONS);

        assertEquals(3, result.relations().size());
        assertEquals(RelationKind.IMPORTS, result.relations().getFirst().kind());
    }

    @Test
    void supertypesAboveTheRelationLimitAreOmittedAndTheImportsStay() throws IOException {
        AnalysisResult result = analyze(new AnalysisLimits(10, 2), THREE_RELATIONS);

        assertEquals(List.of(RelationKind.IMPORTS, RelationKind.EXTENDS),
                result.relations().stream().map(SymbolRelation::kind).toList());
        assertEquals(1, result.diagnostics().size());
        assertTrue(result.diagnostics().getFirst().contains("2 relations par fichier"),
                result.diagnostics().getFirst());
    }

    @Test
    void refusesImportsAboveTheRelationLimit() {
        AnalysisLimits limits = new AnalysisLimits(10, 1);
        String twoImports = "import java.util.List;\nimport java.util.Map;\nclass Job {}\n";

        IOException failure = assertThrows(IOException.class, () -> analyze(limits, twoImports));

        assertTrue(failure.getMessage().contains("plus de 1 relations par fichier"), failure.getMessage());
    }

    @Test
    void aSupertypeReferenceIsKeptUpToItsLengthBoundAndOmittedBeyond() throws IOException {
        // « pay. » plus le nom simple : 16 384 octets, puis un de plus.
        String longest = "B".repeat(16 * 1024 - "pay.".length());

        AnalysisResult accepted = analyze(AnalysisLimits.defaults(), extendsAndImplements(longest));
        AnalysisResult shortened = analyze(AnalysisLimits.defaults(), extendsAndImplements(longest + "B"));

        assertEquals(2, accepted.relations().size());
        assertEquals(List.of(), accepted.diagnostics());
        assertEquals(List.of("pay.Task"), shortened.relations().stream().map(SymbolRelation::target).toList());
        assertEquals(1, shortened.diagnostics().size());
    }

    @Test
    void theVolumeOfSupertypeReferencesIsBoundedPerFile() throws IOException {
        // Chaque relation compte « Child » (5) et sa cible « Base » (4) : neuf caractères.
        String source = "class Child extends Base {}\nclass Other extends Base {}\n";

        AnalysisResult accepted = analyze(new AnalysisLimits(10, 10, 18), source);
        AnalysisResult stopped = analyze(new AnalysisLimits(10, 10, 17), source);

        assertEquals(2, accepted.relations().size());
        assertEquals(List.of(), accepted.diagnostics());
        assertEquals(List.of("Child"), stopped.relations().stream().map(SymbolRelation::source).toList());
        assertEquals(1, stopped.diagnostics().size());
    }

    @Test
    void aLongImportRepeatedAsASupertypeDoesNotMultiplyItsLength() throws IOException {
        StringBuilder source = new StringBuilder("import ").append("a".repeat(16_000)).append(".Base;\n");
        for (int index = 0; index < 200; index++) {
            source.append("class Type").append(index).append(" extends Base {}\n");
        }

        AnalysisResult result = analyze(AnalysisLimits.defaults(), source.toString());

        long characters = result.relations().stream().mapToLong(relation -> relation.target().length()).sum();
        assertTrue(characters <= AnalysisLimits.DEFAULT_MAX_SUPERTYPE_CHARACTERS_PER_FILE + 16_005L,
                () -> "volume retenu : " + characters);
        assertEquals(1, result.diagnostics().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Object value = new Object() { class Base {} class Derived extends Base {} };",
            "enum Mode { FAST { class Base {} class Derived extends Base {} } }",
            "void run(int mode) { switch (mode) { case 1: class Base {} class Derived extends Base {} default: } }",
            "void run(int mode) { switch (mode) { case 1: class Base {} default: class Derived extends Base {} } }"
    })
    void aTypeDeclaredInAnEnclosingBodyHidesThePackage(String member) throws IOException {
        assertEquals(List.of(), supertypes("package com.acme.pay;\nclass Outer { " + member + " }\n"));
    }

    private static String extendsAndImplements(String superclass) {
        return "package pay;\nclass Job extends " + superclass + " implements Task {}\n";
    }

    private List<String> supertypes(String source) throws IOException {
        return analyze(AnalysisLimits.defaults(), source).relations().stream()
                .filter(relation -> relation.kind() != RelationKind.IMPORTS)
                .map(relation -> relation.kind() + " " + relation.source() + " -> " + relation.target())
                .toList();
    }

    private AnalysisResult analyze(AnalysisLimits limits, String source) throws IOException {
        return new JavaParserLanguageAnalyzer(limits).analyze(tempDir, tempDir.resolve("Sample.java"), source);
    }
}
