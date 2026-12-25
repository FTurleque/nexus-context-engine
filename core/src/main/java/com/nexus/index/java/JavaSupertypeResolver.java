package com.nexus.index.java;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Résout le nom d'un supertype avec le seul AST de son fichier (BE-0098) : import explicite, nom
 * qualifié écrit en toutes lettres, ou package du fichier quand aucun import à la demande n'existe.
 * Un nom qui peut désigner autre chose n'est pas résolu.
 */
final class JavaSupertypeResolver {

    private final String packageName;
    private final Map<String, String> explicitImports = new HashMap<>();
    private final boolean onDemandImport;
    /** Types déclarés par nœud englobant ; l'égalité de Node est structurelle, d'où l'identité. */
    private final Map<Node, Set<String>> declaredTypes = new IdentityHashMap<>();

    JavaSupertypeResolver(CompilationUnit unit, String packageName) {
        this.packageName = packageName;
        boolean onDemand = false;
        for (ImportDeclaration declaration : unit.getImports()) {
            if (declaration.isAsterisk()) {
                onDemand = true;
            } else {
                explicitImports.putIfAbsent(
                        declaration.getName().getIdentifier(), declaration.getNameAsString());
            }
        }
        this.onDemandImport = onDemand;
    }

    Optional<String> resolve(TypeDeclaration<?> declaring, ClassOrInterfaceType supertype) {
        String name = supertype.getNameWithScope();
        int separator = name.indexOf('.');
        String first = separator < 0 ? name : name.substring(0, separator);
        if (isDeclaredAround(declaring, first)) {
            return Optional.empty();
        }
        String imported = explicitImports.get(first);
        if (imported != null) {
            return Optional.of(imported + name.substring(first.length()));
        }
        if (separator >= 0 && !Character.isUpperCase(first.charAt(0))) {
            return Optional.of(name);
        }
        if (onDemandImport) {
            return Optional.empty();
        }
        return Optional.of(packageName.isBlank() ? name : packageName + "." + name);
    }

    /** Un type membre d'un type englobant, ou local à un bloc englobant, masque imports et package. */
    private boolean isDeclaredAround(TypeDeclaration<?> declaring, String simpleName) {
        Optional<Node> enclosing = declaring.getParentNode();
        while (enclosing.isPresent()) {
            Node node = enclosing.get();
            if ((node instanceof TypeDeclaration<?> || node instanceof BlockStmt)
                    && declaredTypes.computeIfAbsent(node, JavaSupertypeResolver::typesDeclaredIn)
                            .contains(simpleName)) {
                return true;
            }
            enclosing = node.getParentNode();
        }
        return false;
    }

    private static Set<String> typesDeclaredIn(Node node) {
        Set<String> names = new HashSet<>();
        for (Node child : node.getChildNodes()) {
            if (child instanceof TypeDeclaration<?> member) {
                names.add(member.getNameAsString());
            } else if (node instanceof BlockStmt) {
                // Une classe locale est portée par une instruction de déclaration du bloc.
                child.getChildNodes().stream()
                        .filter(TypeDeclaration.class::isInstance)
                        .map(local -> ((TypeDeclaration<?>) local).getNameAsString())
                        .forEach(names::add);
            }
        }
        return names;
    }
}
