package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.testsupport.ImportedUsages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Le nom qualifié écrit par JDT LS dans une relation est celui du symbole : un nom court se retrouve par lui. */
class JdtShortSymbolUsagesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void findsTheUsagesOfATwoCharacterType(@TempDir Path temporaryDirectory) throws Exception {
        Path project = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path id = Files.writeString(project.resolve("Id.java"), "package demo;\nclass Id {}\n");
        Path order = Files.writeString(project.resolve("Order.java"), "package demo;\nclass Order extends Id {}\n");
        var configuration = JdtProviders.configuration(
                temporaryDirectory.resolve("jdtls"), temporaryDirectory.resolve("workspaces"), "java",
                Duration.ofSeconds(5), 20);
        var session = new OneReferenceSession(
                id.toRealPath().toUri().toString(), order.toRealPath().toUri().toString());

        CodeIntelligenceSnapshot snapshot =
                JdtProviders.of(configuration, (ignored, root) -> session, JSON).analyze(project);

        assertEquals(List.of("demo.Order -> demo.Id"),
                ImportedUsages.of(temporaryDirectory.resolve("home"), project, snapshot, "id"));
    }

    /** Un type par fichier, en ligne 1 ; {@code Id} est référencé par {@code Order}. */
    private record OneReferenceSession(String idUri, String orderUri)
            implements JdtSession {

        @Override
        public void initialize() {
            // Aucun échange préalable avec un faux serveur.
        }

        @Override
        public JsonNode request(String method, JsonNode params) throws IOException {
            String uri = params.path("textDocument").path("uri").asText("");
            return switch (method) {
                case "textDocument/documentSymbol" -> JSON.readTree("""
                        [{"name":"%s","kind":5,"range":%s,"selectionRange":%s}]
                        """.formatted(uri.equals(idUri) ? "Id" : "Order", range(20), range(8)));
                case "textDocument/references" -> uri.equals(idUri)
                        ? JSON.readTree("[{\"uri\":\"%s\",\"range\":%s}]".formatted(orderUri, range(8)))
                        : JSON.createArrayNode();
                default -> JSON.createArrayNode();
            };
        }

        private static String range(int endCharacter) {
            return "{\"start\":{\"line\":1,\"character\":6},\"end\":{\"line\":1,\"character\":%d}}"
                    .formatted(endCharacter);
        }

        @Override
        public void notify(String method, JsonNode params) {
            // Le faux serveur ignore les notifications.
        }

        @Override
        public void close() {
            // Rien à fermer.
        }
    }
}
