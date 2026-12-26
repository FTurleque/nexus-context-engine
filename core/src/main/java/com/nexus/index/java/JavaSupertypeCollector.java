package com.nexus.index.java;

import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithImplements;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.nexus.index.AnalysisLimits;
import com.nexus.index.CodeIntelligenceMetadataPolicy;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolRelation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ajoute les supertypes d'un fichier à ses relations, sans jamais refuser le fichier : l'héritage
 * enrichit un index qui existe sans lui. Une référence trop longue est omise ; à la borne de relations
 * ou de volume, la collecte s'arrête. Chaque omission donne un diagnostic.
 */
final class JavaSupertypeCollector {

    private final AnalysisLimits limits;
    private final JavaSupertypeResolver resolver;
    private final List<SymbolRelation> relations;
    private int retainedCharacters;
    private int oversizedReferences;
    private String stopReason;

    JavaSupertypeCollector(AnalysisLimits limits, JavaSupertypeResolver resolver, List<SymbolRelation> relations) {
        this.limits = limits;
        this.resolver = resolver;
        this.relations = relations;
    }

    void collect(TypeDeclaration<?> type, String qualifiedName) {
        supertypes(type).forEach((kind, declaredTypes) -> {
            for (ClassOrInterfaceType declared : declaredTypes) {
                if (stopReason != null) {
                    return;
                }
                Optional<String> target = resolver.resolve(type, declared);
                target.ifPresent(name -> add(kind, qualifiedName, name));
            }
        });
    }

    List<String> diagnostics() {
        List<String> diagnostics = new ArrayList<>();
        if (oversizedReferences > 0) {
            diagnostics.add(oversizedReferences + " supertype(s) omis, référence de plus de "
                    + CodeIntelligenceMetadataPolicy.MAX_RELATION_REFERENCE_UTF8_BYTES + " octets");
        }
        if (stopReason != null) {
            diagnostics.add("supertypes suivants omis, borne atteinte : " + stopReason);
        }
        return diagnostics;
    }

    private void add(RelationKind kind, String source, String target) {
        if (!CodeIntelligenceMetadataPolicy.isRelationReferenceWithinBound(source)
                || !CodeIntelligenceMetadataPolicy.isRelationReferenceWithinBound(target)) {
            oversizedReferences++;
        } else if (relations.size() >= limits.maxRelationsPerFile()) {
            stopReason = limits.maxRelationsPerFile() + " relations par fichier";
        } else if (source.length() + target.length() > limits.maxSupertypeCharactersPerFile() - retainedCharacters) {
            stopReason = limits.maxSupertypeCharactersPerFile() + " caractères de supertypes par fichier";
        } else {
            retainedCharacters += source.length() + target.length();
            relations.add(new SymbolRelation(kind, source, target));
        }
    }

    /** Supertypes déclarés par genre de relation, dans l'ordre EXTENDS puis IMPLEMENTS. */
    private static Map<RelationKind, List<ClassOrInterfaceType>> supertypes(TypeDeclaration<?> type) {
        Map<RelationKind, List<ClassOrInterfaceType>> supertypes = new EnumMap<>(RelationKind.class);
        if (type instanceof ClassOrInterfaceDeclaration declaration) {
            supertypes.put(RelationKind.EXTENDS, declaration.getExtendedTypes());
        }
        if (type instanceof NodeWithImplements<?> declaration) {
            supertypes.put(RelationKind.IMPLEMENTS, declaration.getImplementedTypes());
        }
        return supertypes;
    }
}
