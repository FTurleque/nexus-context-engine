package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.ScannedFile;
import com.nexus.index.jdt.JdtSymbolMapper.ProviderSymbol;
import com.nexus.security.SafeFileIO;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ouvre les documents d'une session JDT LS et collecte leurs symboles sous le plafond du snapshot. */
final class JdtSymbolCollector {

    private final JdtSnapshotLimits snapshotLimits;
    private final JdtSymbolMapper symbolMapper;
    private final JdtDocumentMessages messages;

    JdtSymbolCollector(ObjectMapper objectMapper, JdtSnapshotLimits snapshotLimits) {
        this.snapshotLimits = snapshotLimits;
        this.symbolMapper = new JdtSymbolMapper(snapshotLimits);
        this.messages = new JdtDocumentMessages(objectMapper);
    }

    /** Laisse les documents ouverts pour les requêtes de relations. */
    CollectedSymbols collect(JdtSession session, List<ScannedFile> files) throws IOException {
        Map<String, List<ProviderSymbol>> symbolsByPath = new LinkedHashMap<>();
        Set<String> openedUris = new LinkedHashSet<>();
        List<IndexedSymbol> indexedSymbols = new ArrayList<>();
        for (ScannedFile file : files) {
            int remainingSymbols = snapshotLimits.maxSymbols() - indexedSymbols.size();
            if (remainingSymbols <= 0) {
                throw JdtSnapshotLimits.exceeded(snapshotLimits.maxSymbols(), "symboles");
            }

            String content = SafeFileIO.readStringNoFollow(file.absolutePath());
            String uri = file.absolutePath().toUri().toString();
            // Deux chemins peuvent désigner le même fichier (jonction interne) : LSP n'admet qu'une ouverture.
            if (openedUris.add(uri)) {
                session.notify("textDocument/didOpen", messages.didOpenParams(uri, content));
            }
            JsonNode response = session.request("textDocument/documentSymbol", messages.textDocumentParams(uri));
            List<ProviderSymbol> fileSymbols = symbolMapper.parseDocumentSymbols(
                    response,
                    file.relativePath(),
                    uri,
                    JdtSymbolMapper.packageName(content),
                    JdtSymbolMapper.countSourceLines(content),
                    remainingSymbols);
            symbolsByPath.put(file.relativePath(), fileSymbols);
            fileSymbols.stream()
                    .map(symbol -> new IndexedSymbol(symbol.relativePath(), symbol.symbol()))
                    .forEach(indexedSymbols::add);
        }
        return new CollectedSymbols(symbolsByPath, List.copyOf(indexedSymbols), openedUris);
    }

    void closeDocuments(JdtSession session, CollectedSymbols symbols) throws IOException {
        for (String uri : symbols.openedUris()) {
            session.notify("textDocument/didClose", messages.didCloseParams(uri));
        }
    }

    /** Symboles par chemin et à plat, et URI ouvertes, dans l'ordre des fichiers collectés. */
    record CollectedSymbols(
            Map<String, List<ProviderSymbol>> byPath, List<IndexedSymbol> indexed, Set<String> openedUris) {
    }
}
