package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nexus.index.IndexedRelation;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolRelation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.nexus.index.jdt.JdtSymbolMapper.*;
import static com.nexus.index.jdt.JdtLocationMapper.*;

/** Composant interne du provider JDT LS. */
final class JdtRelationCollector {
    private static final double JDT_CONFIDENCE = 1.0d;
    private final ObjectMapper objectMapper;
    private final JdtSnapshotLimits snapshotLimits;
    private final JdtDocumentMessages messages;
    JdtRelationCollector(ObjectMapper mapper, JdtSnapshotLimits limits) {
        this.objectMapper = mapper; this.snapshotLimits = limits; this.messages = new JdtDocumentMessages(mapper);
    }

    /** Interroge le serveur pour chaque symbole, dans l'ordre reçu, selon son genre. */
    List<IndexedRelation> collect(
            JdtSession session,
            Path projectRoot,
            Map<String, List<ProviderSymbol>> symbolsByPath,
            List<ProviderSymbol> queriedSymbols) throws IOException {
        Map<String, IndexedRelation> relations = new LinkedHashMap<>();
        for (ProviderSymbol symbol : queriedSymbols) {
            collectReferences(session, projectRoot, symbolsByPath, symbol, relations);
            if (supportsImplementationQuery(symbol.symbol().kind())) {
                collectImplementations(session, projectRoot, symbolsByPath, symbol, relations);
            }
            if (isType(symbol.symbol().kind())) {
                collectTypeHierarchy(session, projectRoot, symbolsByPath, symbol, relations);
            }
            if (isCallable(symbol.symbol().kind())) {
                collectCallHierarchy(session, projectRoot, symbolsByPath, symbol, relations);
            }
        }
        return List.copyOf(relations.values());
    }

    private void collectReferences(
            JdtSession session,
            Path projectRoot,
            Map<String, List<ProviderSymbol>> symbolsByPath,
            ProviderSymbol symbol,
            Map<String, IndexedRelation> relations) throws IOException {
        ObjectNode params = messages.positionParams(symbol);
        ObjectNode context = objectMapper.createObjectNode();
        context.put("includeDeclaration", false);
        params.set("context", context);
        JsonNode response = session.request("textDocument/references", params);
        for (JsonNode locationNode : arrayElements(response)) {
            LocationRef location = locationFrom(locationNode, projectRoot);
            if (location == null) {
                continue;
            }
            String source = referenceAt(symbolsByPath, location);
            addRelation(
                    relations,
                    location.relativePath(),
                    RelationKind.REFERENCES,
                    source,
                    symbol.symbol().qualifiedName());
        }
    }

    private void collectImplementations(
            JdtSession session,
            Path projectRoot,
            Map<String, List<ProviderSymbol>> symbolsByPath,
            ProviderSymbol symbol,
            Map<String, IndexedRelation> relations) throws IOException {
        JsonNode response = session.request("textDocument/implementation", messages.positionParams(symbol));
        for (JsonNode locationNode : arrayElements(response)) {
            LocationRef implementation = locationFrom(locationNode, projectRoot);
            if (implementation == null) {
                continue;
            }
            String implementationRef = referenceAt(symbolsByPath, implementation);
            addRelation(
                    relations,
                    implementation.relativePath(),
                    RelationKind.IMPLEMENTS,
                    implementationRef,
                    symbol.symbol().qualifiedName());
        }
    }

    private void collectTypeHierarchy(
            JdtSession session,
            Path projectRoot,
            Map<String, List<ProviderSymbol>> symbolsByPath,
            ProviderSymbol symbol,
            Map<String, IndexedRelation> relations) throws IOException {
        JsonNode prepared = session.request("textDocument/prepareTypeHierarchy", messages.positionParams(symbol));
        for (JsonNode item : arrayElements(prepared)) {
            ObjectNode itemParams = objectMapper.createObjectNode();
            itemParams.set("item", item);

            JsonNode supertypes = session.request("typeHierarchy/supertypes", itemParams);
            for (JsonNode supertype : arrayElements(supertypes)) {
                LocationRef target = hierarchyLocation(supertype, projectRoot);
                if (target == null) {
                    continue;
                }
                String targetRef = hierarchyReference(symbolsByPath, target, supertype.path("name").asText("<unknown>"));
                RelationKind kind = hierarchyKind(symbol.lspKind(), supertype.path("kind").asInt());
                addRelation(
                        relations,
                        symbol.relativePath(),
                        kind,
                        symbol.symbol().qualifiedName(),
                        targetRef);
            }

            JsonNode subtypes = session.request("typeHierarchy/subtypes", itemParams);
            for (JsonNode subtype : arrayElements(subtypes)) {
                LocationRef source = hierarchyLocation(subtype, projectRoot);
                if (source == null) {
                    continue;
                }
                String sourceRef = hierarchyReference(symbolsByPath, source, subtype.path("name").asText("<unknown>"));
                RelationKind kind = hierarchyKind(subtype.path("kind").asInt(), symbol.lspKind());
                addRelation(
                        relations,
                        source.relativePath(),
                        kind,
                        sourceRef,
                        symbol.symbol().qualifiedName());
            }
        }
    }

    private void collectCallHierarchy(
            JdtSession session,
            Path projectRoot,
            Map<String, List<ProviderSymbol>> symbolsByPath,
            ProviderSymbol symbol,
            Map<String, IndexedRelation> relations) throws IOException {
        JsonNode prepared = session.request("textDocument/prepareCallHierarchy", messages.positionParams(symbol));
        for (JsonNode item : arrayElements(prepared)) {
            ObjectNode itemParams = objectMapper.createObjectNode();
            itemParams.set("item", item);

            JsonNode outgoingCalls = session.request("callHierarchy/outgoingCalls", itemParams);
            for (JsonNode call : arrayElements(outgoingCalls)) {
                JsonNode to = call.path("to");
                LocationRef target = hierarchyLocation(to, projectRoot);
                if (target == null) {
                    continue;
                }
                String targetRef = hierarchyReference(symbolsByPath, target, to.path("name").asText("<unknown>"));
                addRelation(
                        relations,
                        symbol.relativePath(),
                        RelationKind.CALLS,
                        symbol.symbol().qualifiedName(),
                        targetRef);
            }

            JsonNode incomingCalls = session.request("callHierarchy/incomingCalls", itemParams);
            for (JsonNode call : arrayElements(incomingCalls)) {
                JsonNode from = call.path("from");
                LocationRef source = hierarchyLocation(from, projectRoot);
                if (source == null) {
                    continue;
                }
                String sourceRef = hierarchyReference(symbolsByPath, source, from.path("name").asText("<unknown>"));
                addRelation(
                        relations,
                        source.relativePath(),
                        RelationKind.CALLS,
                        sourceRef,
                        symbol.symbol().qualifiedName());
            }
        }
    }

    void addRelation(
            Map<String, IndexedRelation> relations,
            String relativePath,
            RelationKind kind,
            String source,
            String target) throws IOException {
        if (source == null || target == null || source.isBlank() || target.isBlank() || source.equals(target)) {
            return;
        }
        String key = relativePath + "|" + kind + "|" + source + "|" + target;
        if (relations.containsKey(key)) {
            return;
        }
        if (relations.size() >= snapshotLimits.maxRelations()) {
            throw JdtSnapshotLimits.exceeded(snapshotLimits.maxRelations(), "relations");
        }
        SymbolRelation relation = new SymbolRelation(kind, source, target, JDT_CONFIDENCE, SOURCE_PROVIDER);
        relations.put(key, new IndexedRelation(relativePath, relation));
    }

}
