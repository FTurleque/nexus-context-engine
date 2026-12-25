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
        // JavaParser n'est pas partagé entre indexations concurrentes : conserver une instance
        // locale évite un état parseur partagé. Les faits sont collectés avec des parcours bornés
        // afin qu'un fichier synthétique dense ne puisse pas matérialiser des listes sans limite.
        JavaParser parser = new JavaParser(new ParserConfiguration().setLanguageLevel(LANGUAGE_LEVEL));
        var parseResult = parser.parse(source);
        if (!parseResult.isSuccessful()) {
            throw new IOException(
                    "Impossible d'analyser complètement le fichier Java 21 : " + file
                            + " (" + parseResult.getProblems().size() + " problème(s) de parsing)");
        }
        CompilationUnit unit = parseResult.getResult()
                .orElseThrow(() -> new IOException("Impossible d'analyser le fichier Java 21 : " + file));
        String packageName = unit.getPackageDeclaration()
                .map(declaration -> declaration.getNameAsString())
                .orElse("");

        List<CodeSymbol> symbols = new ArrayList<>();
        List<SymbolRelation> relations = new ArrayList<>();
        try {
            unit.walk(TypeDeclaration.class, type -> type.getRange().ifPresent(range -> {
                requireSymbolCapacity(file, symbols);
                symbols.add(new CodeSymbol(
                        symbolKind(type),
                        type.getNameAsString(),
                        qualifiedOwner(packageName, type),
                        type.getNameAsString(),
                        range.begin.line,
                        range.end.line));
            }));

            unit.walk(MethodDeclaration.class, method -> method.getRange().ifPresent(range -> {
                requireSymbolCapacity(file, symbols);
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
                requireSymbolCapacity(file, symbols);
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
                requireRelationCapacity(file, relations);
                relations.add(new SymbolRelation(
                        RelationKind.IMPORTS,
                        relationSource,
                        declaration.getNameAsString()));
            }
        } catch (AnalysisLimitExceededException exceeded) {
            throw new IOException(exceeded.getMessage(), exceeded);
        }

        JavaSupertypeCollector supertypes = new JavaSupertypeCollector(
                limits, new JavaSupertypeResolver(unit, packageName), relations);
        unit.walk(TypeDeclaration.class, type -> supertypes.collect(type, qualifiedOwner(packageName, type)));

        return new AnalysisResult(file, "java", symbols, relations, supertypes.diagnostics());
    }

    private void requireSymbolCapacity(Path file, List<CodeSymbol> symbols) {
        if (symbols.size() >= limits.maxSymbolsPerFile()) {
            throw new AnalysisLimitExceededException(
                    "Analyse Java refusée pour " + file + " : plus de "
                            + limits.maxSymbolsPerFile() + " symboles par fichier");
        }
    }

    private void requireRelationCapacity(Path file, List<SymbolRelation> relations) {
        if (relations.size() >= limits.maxRelationsPerFile()) {
            throw new AnalysisLimitExceededException(
                    "Analyse Java refusée pour " + file + " : plus de "
                            + limits.maxRelationsPerFile() + " relations par fichier");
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
