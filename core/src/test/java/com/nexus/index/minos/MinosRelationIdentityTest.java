package com.nexus.index.minos;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.testsupport.ImportedUsages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MinosRelationIdentityTest {

    @Test
    void keepsDistinctFileProvenanceAndMaximumConfidence(@TempDir Path temporaryDirectory) throws Exception {
        Path project = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = Files.createDirectories(project.resolve("src"));
        Files.writeString(source.resolve("One.ts"), "export const one = 1;\n");
        Files.writeString(source.resolve("Two.ts"), "export const two = 2;\n");

        ObjectMapper mapper = new ObjectMapper();
        ObjectNode document = document(mapper, project);
        var relations = document.withArray("relations");

        addRelation(relations.addObject(), "one-low", "src/One.ts", 0.40d);
        addRelation(relations.addObject(), "two", "src/Two.ts", 0.80d);
        addRelation(relations.addObject(), "one-high", "src/One.ts", 0.90d);
        addRelation(relations.addObject(), "one-high-duplicate", "src/One.ts", 0.90d);

        CodeIntelligenceSnapshot snapshot = new MinosCodeIndexImporter(ProjectScanners.withDefaults())
                .importPayload(project, mapper.writeValueAsString(document));

        assertEquals(2, snapshot.relations().size());
        assertEquals(0.90d, confidenceFor(snapshot, "src/One.ts"));
        assertEquals(0.80d, confidenceFor(snapshot, "src/Two.ts"));
    }

    /** MINOS nomme le symbole et l'extrémité de relation de la même façon : un nom court se retrouve par lui. */
    @Test
    void findsTheUsagesOfATwoCharacterType(@TempDir Path temporaryDirectory) throws Exception {
        Path project = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = Files.createDirectories(project.resolve("src"));
        Files.writeString(source.resolve("Id.ts"), "export class Id {}\n");
        Files.writeString(source.resolve("Order.ts"), "export class Order {}\n");
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode document = document(mapper, project);
        ObjectNode symbol = document.withArray("symbols").addObject();
        symbol.put("id", "target-id");
        symbol.put("symbolKey", "key-target-id");
        symbol.put("filePath", "src/Id.ts");
        symbol.put("kind", "CLASS");
        symbol.put("name", "Id");
        symbol.put("qualifiedName", "demo.Id");
        symbol.put("signature", "Id");
        symbol.put("language", "typescript");
        symbol.put("startLine", 1);
        symbol.put("endLine", 1);
        symbol.put("resolutionStatus", "RESOLVED");
        ObjectNode relation = document.withArray("relations").addObject();
        addRelation(relation, "usage", "src/Order.ts", 1.0d);
        relation.put("targetQualifiedName", "demo.Id");

        CodeIntelligenceSnapshot snapshot = new MinosCodeIndexImporter(ProjectScanners.withDefaults())
                .importPayload(project, mapper.writeValueAsString(document));

        assertEquals(List.of("demo.Source -> demo.Id"),
                ImportedUsages.of(temporaryDirectory.resolve("home"), project, snapshot, "id"));
    }

    private static ObjectNode document(ObjectMapper mapper, Path project) throws IOException {
        ObjectNode document = mapper.createObjectNode();
        document.put("contractVersion", "1");
        document.put("producer", "MINOS");
        ObjectNode projectNode = document.putObject("project");
        projectNode.put("id", "project-id");
        projectNode.put("name", "fixture");
        projectNode.put("rootPath", project.toRealPath().toString());
        projectNode.put("snapshotId", "snapshot-1");
        document.putArray("symbols");
        document.putArray("relations");
        document.putArray("limitations");
        return document;
    }

    private static void addRelation(ObjectNode relation, String id, String path, double confidence) {
        relation.put("id", id);
        relation.put("filePath", path);
        relation.put("kind", "REFERENCES");
        relation.put("sourceId", "source-id");
        relation.put("sourceQualifiedName", "demo.Source");
        relation.put("targetId", "target-id");
        relation.put("targetQualifiedName", "demo.Target");
        relation.put("resolutionStatus", "RESOLVED");
        relation.put("nature", "DERIVED");
        relation.put("confidence", confidence);
        relation.putArray("evidence");
    }

    private static double confidenceFor(CodeIntelligenceSnapshot snapshot, String relativePath) {
        return snapshot.relations().stream()
                .filter(relation -> relativePath.equals(relation.relativePath()))
                .findFirst()
                .orElseThrow()
                .relation()
                .confidence();
    }
}
