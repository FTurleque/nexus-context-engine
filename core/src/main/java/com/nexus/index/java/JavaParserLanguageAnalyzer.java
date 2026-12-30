package com.nexus.index.java;

import com.nexus.paths.RepositoryPath;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.nexus.index.AnalysisLimits;
import com.nexus.index.AnalysisRefusedException;
import com.nexus.index.AnalysisResult;
import com.nexus.index.CodeSymbol;
import com.nexus.index.LanguageAnalyzer;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolKind;
import com.nexus.index.SymbolRelation;
import com.nexus.security.SafeFileIO;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class JavaParserLanguageAnalyzer implements LanguageAnalyzer {

    private static final ParserConfiguration.LanguageLevel LANGUAGE_LEVEL =
            ParserConfiguration.LanguageLevel.JAVA_21;

    private final AnalysisLimits limits;

    public JavaParserLanguageAnalyzer() {
        this(AnalysisLimits.defaults());
    }

    public JavaParserLanguageAnalyzer(AnalysisLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    @Override
    public boolean supports(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".java");
    }

    @Override
    public AnalysisResult analyze(Path projectRoot, Path file) throws IOException {
        return analyze(projectRoot, file, SafeFileIO.readStringNoFollow(file));
    }

    @Override
    public AnalysisResult analyze(Path projectRoot, Path file, String source) throws IOException {
        Objects.requireNonNull(source, "source");
        // Hors du try : une initialisation qui échoue n'est pas l'erreur de ce fichier.
        initializeParser();
        try {
            return analyzeSource(projectRoot, file, source);
        } catch (AnalysisLimitExceededException exceeded) {
            throw new AnalysisRefusedException(exceeded.getMessage());
        } catch (StackOverflowError tooDeep) {
            // Une JVM différente accepte une autre profondeur : aucun seuil n'est annoncé.
            throw new AnalysisRefusedException("imbrication trop profonde pour l'analyseur Java");
        }
    }

    private AnalysisResult analyzeSource(Path projectRoot, Path file, String source) throws IOException {
        // JavaParser n'est pas partagé entre indexations concurrentes : conserver une instance
        // locale évite un état parseur partagé. Les faits sont collectés avec des parcours bornés
        // afin qu'un fichier synthétique dense ne puisse pas matérialiser des listes sans limite.
        JavaParser parser = newParser();
        var parseResult = parser.parse(source);
        if (!parseResult.isSuccessful()) {
            throw new AnalysisRefusedException(
                    "syntaxe Java 21 invalide, " + parseResult.getProblems().size() + " problème(s)");
        }
        CompilationUnit unit = parseResult.getResult()
                .orElseThrow(() -> new AnalysisRefusedException("aucune unité de compilation Java 21"));
        String packageName = unit.getPackageDeclaration()
                .map(declaration -> declaration.getNameAsString())
                .orElse("");

        List<CodeSymbol> symbols = new ArrayList<>();
        List<SymbolRelation> relations = new ArrayList<>();
        unit.walk(TypeDeclaration.class, type -> type.getRange().ifPresent(range -> {
            requireSymbolCapacity(symbols);
            symbols.add(new CodeSymbol(
                    symbolKind(type),
                    type.getNameAsString(),
                    qualifiedOwner(packageName, type),
                    type.getNameAsString(),
                    range.begin.line,
                    range.end.line));
        }));

        unit.walk(MethodDeclaration.class, method -> method.getRange().ifPresent(range -> {
            requireSymbolCapacity(symbols);
            String qualifiedName = qualifiedOwner(packageName, method)
                    + "#" + method.getSignature().asString();
            symbols.add(new CodeSymbol(
                    SymbolKind.METHOD,
                    method.getNameAsString(),
                    qualifiedName,
                    method.getSignature().asString(),
                    range.begin.line,
                    range.end.line));
        }));

        unit.walk(ConstructorDeclaration.class, constructor -> constructor.getRange().ifPresent(range -> {
            requireSymbolCapacity(symbols);
            String qualifiedName = qualifiedOwner(packageName, constructor)
                    + "#" + constructor.getSignature().asString();
            symbols.add(new CodeSymbol(
                    SymbolKind.CONSTRUCTOR,
                    constructor.getNameAsString(),
                    qualifiedName,
                    constructor.getSignature().asString(),
                    range.begin.line,
                    range.end.line));
        }));

        String relationSource = RepositoryPath.encode(projectRoot.relativize(file));
        for (ImportDeclaration declaration : unit.getImports()) {
            requireRelationCapacity(relations);
            relations.add(new SymbolRelation(
                    RelationKind.IMPORTS,
                    relationSource,
                    declaration.getNameAsString()));
        }

        JavaSupertypeCollector supertypes = new JavaSupertypeCollector(
                limits, new JavaSupertypeResolver(unit, packageName), relations);
        unit.walk(TypeDeclaration.class, type -> supertypes.collect(type, qualifiedOwner(packageName, type)));

        return new AnalysisResult(file, "java", symbols, relations, supertypes.diagnostics());
    }

    private static JavaParser newParser() {
        return new JavaParser(new ParserConfiguration().setLanguageLevel(LANGUAGE_LEVEL));
    }

    /** Source qui emploie la grammaire courante de Java 21, pour {@link #initializeParser()}. */
    private static final String INITIALIZATION_SOURCE = """
            package nexus;
            import java.util.List;
            @Deprecated
            abstract sealed class Main<T extends Number & Runnable> extends Base<T> implements Runnable permits Sub {
                @interface Marker { int value() default 1; }
                enum Kind { A(1) { }, B; Kind(int... v) { } }
                record Pair(int a, @Marker(2) String... b) { Pair { assert a > 0 : "a"; } }
                interface Call { default void run() { } }
                static final int[][] VALUES = {{1}, {2}};
                static { System.out.println(Main.class); }
                Main(int a) { this(); }
                Main() { super(); }
                <U> Object run(List<? super U> list, Object y) throws Exception {
                    int[] array = new int[3]; array[0] += -1 * (2 + 3); int i = 0;
                    outer:
                    for (int j = 0; j < 3; j++) { if (j == 2) continue outer; else break; }
                    for (var item : list) { ; }
                    while (true) { i++; break; }
                    do { --i; } while (i > 0 && !false);
                    synchronized (this) { class Local { } record Inner() { } }
                    try (var in = open()) { throw new Exception(); } catch (RuntimeException | Error e) { throw e; } finally { }
                    switch (i) { case 1: break; default: }
                    Call call = () -> { }; Object text = \"""
                        t\"""; Object ref = Main::<String>new;
                    if (y instanceof Pair(int a, var b) || y instanceof String s) { return null; }
                    return switch (y) { case String t when t.isEmpty() -> 'c'; default -> { yield i > 0 ? 1L : (Object) 2.0; } };
                }
            }
            """;

    /** Vrai après une initialisation réussie : un échec passager laisse le fichier suivant la reprendre. */
    private static volatile boolean parserInitialized;

    /**
     * Une classe dont l'initialisation échoue faute de pile reste inutilisable jusqu'à l'arrêt de la JVM, et
     * ferait échouer tous les fichiers suivants. JavaParser analyse donc un source interne avant le premier
     * fichier, à une profondeur d'appel fixe. Deux threads peuvent le faire ensemble, sans effet.
     */
    private static void initializeParser() {
        if (parserInitialized) {
            return;
        }
        Path root = Path.of("").toAbsolutePath();
        try {
            new JavaParserLanguageAnalyzer().analyzeSource(root, root.resolve("Main.java"), INITIALIZATION_SOURCE);
        } catch (IOException refused) {
            throw new IllegalStateException("Le source d'initialisation de l'analyseur Java est refusé", refused);
        }
        parserInitialized = true;
    }

    private void requireSymbolCapacity(List<CodeSymbol> symbols) {
        if (symbols.size() >= limits.maxSymbolsPerFile()) {
            throw new AnalysisLimitExceededException(
                    "plus de " + limits.maxSymbolsPerFile() + " symboles par fichier");
        }
    }

    private void requireRelationCapacity(List<SymbolRelation> relations) {
        if (relations.size() >= limits.maxRelationsPerFile()) {
            throw new AnalysisLimitExceededException(
                    "plus de " + limits.maxRelationsPerFile() + " relations par fichier");
        }
    }

    private static SymbolKind symbolKind(TypeDeclaration<?> type) {
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            return declaration.isInterface() ? SymbolKind.INTERFACE : SymbolKind.CLASS;
        }
        if (type instanceof RecordDeclaration) {
            return SymbolKind.RECORD;
        }
        if (type instanceof EnumDeclaration) {
            return SymbolKind.ENUM;
        }
        if (type instanceof AnnotationDeclaration) {
            return SymbolKind.ANNOTATION;
        }
        return SymbolKind.TYPE;
    }

    private static String qualifiedOwner(String packageName, Node node) {
        List<String> typeNames = new ArrayList<>();
        Node current = node;
        while (current != null) {
            if (current instanceof TypeDeclaration<?> type) {
                typeNames.add(0, type.getNameAsString());
            }
            current = current.getParentNode().orElse(null);
        }
        String owner = typeNames.isEmpty() ? "<unknown>" : String.join(".", typeNames);
        return qualify(packageName, owner);
    }

    private static String qualify(String packageName, String name) {
        return packageName.isBlank() ? name : packageName + "." + name;
    }

    private static final class AnalysisLimitExceededException extends RuntimeException {
        private AnalysisLimitExceededException(String message) {
            super(message);
        }
    }
}
