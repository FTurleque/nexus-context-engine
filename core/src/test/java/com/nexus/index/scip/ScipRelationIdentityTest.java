package com.nexus.index.scip;

import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.RelationKind;
import com.nexus.testsupport.ImportedUsages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScipRelationIdentityTest {

    @Test
    void keepsSameLogicalRelationFromDistinctDocuments(@TempDir Path temporaryDirectory) throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path sourceDirectory = Files.createDirectories(projectRoot.resolve("src"));
        Files.writeString(sourceDirectory.resolve("One.java"), "class One {}\n");
        Files.writeString(sourceDirectory.resolve("Two.java"), "class Two {}\n");
        String source = "scip-java maven demo app 1.0 demo/Source#";
        String target = "scip-java maven demo api 1.0 demo/Target#";

        byte[] relationship = message(
                stringField(1, target),
                varintField(2, 1));
        byte[] symbolInformation = message(
                stringField(1, source),
                messageField(4, relationship),
                varintField(5, 7),
                stringField(6, "Source"));
        byte[] firstDocument = message(
                stringField(1, "src/One.java"),
                messageField(3, symbolInformation));
        byte[] secondDocument = message(
                stringField(1, "src/Two.java"),
                messageField(3, symbolInformation));
        Files.write(
                projectRoot.resolve("index.scip"),
                message(messageField(2, firstDocument), messageField(2, secondDocument)));

        CodeIntelligenceSnapshot snapshot = new ScipCodeIndexImporter()
                .importIndex(projectRoot)
                .orElseThrow();

        Set<String> paths = snapshot.relations().stream()
                .filter(relation -> relation.relation().kind() == RelationKind.REFERENCES)
                .filter(relation -> source.equals(relation.relation().source()))
                .filter(relation -> target.equals(relation.relation().target()))
                .map(relation -> relation.relativePath())
                .collect(Collectors.toSet());

        assertEquals(Set.of("src/One.java", "src/Two.java"), paths);
    }

    /** Le symbole SCIP, écrit tel quel des deux côtés, relie le nom court {@code Id} à ses usages. */
    @Test
    void findsTheUsagesOfATwoCharacterType(@TempDir Path temporaryDirectory) throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path sourceDirectory = Files.createDirectories(projectRoot.resolve("src"));
        Files.writeString(sourceDirectory.resolve("Id.java"), "class Id {}\n");
        Files.writeString(sourceDirectory.resolve("Order.java"), "class Order extends Id {}\n");
        String id = "scip-java maven demo app 1.0 demo/Id#";
        byte[] nameRange = {0, 6, 8};
        byte[] idDocument = message(
                stringField(1, "src/Id.java"),
                messageField(2, message(messageField(1, nameRange), stringField(2, id), varintField(3, 1))),
                messageField(3, message(stringField(1, id), varintField(5, 7), stringField(6, "Id"))));
        byte[] orderDocument = message(
                stringField(1, "src/Order.java"),
                messageField(2, message(messageField(1, nameRange), stringField(2, id))));
        Files.write(projectRoot.resolve("index.scip"),
                message(messageField(2, idDocument), messageField(2, orderDocument)));

        CodeIntelligenceSnapshot snapshot = new ScipCodeIndexImporter().importIndex(projectRoot).orElseThrow();

        assertEquals(List.of("src/Order.java -> " + id),
                ImportedUsages.of(temporaryDirectory.resolve("home"), projectRoot, snapshot, "id"));
    }

    private static byte[] message(byte[]... fields) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (byte[] field : fields) {
            output.write(field);
        }
        return output.toByteArray();
    }

    private static byte[] stringField(int fieldNumber, String value) throws IOException {
        return messageField(fieldNumber, value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static byte[] messageField(int fieldNumber, byte[] payload) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        writeVarint(output, ((long) fieldNumber << 3) | 2L);
        writeVarint(output, payload.length);
        output.write(payload);
        return output.toByteArray();
    }

    private static byte[] varintField(int fieldNumber, long value) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        writeVarint(output, (long) fieldNumber << 3);
        writeVarint(output, value);
        return output.toByteArray();
    }

    private static void writeVarint(ByteArrayOutputStream output, long value) {
        long remaining = value;
        while ((remaining & ~0x7fL) != 0L) {
            output.write((int) ((remaining & 0x7fL) | 0x80L));
            remaining >>>= 7;
        }
        output.write((int) remaining);
    }
}
