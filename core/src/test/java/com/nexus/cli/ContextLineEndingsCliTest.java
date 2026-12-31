package com.nexus.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.config.NexusPaths;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Les lignes d'un fragment sont jointes par LF, quels que soient le système et les fins de ligne du fichier : la
 * sortie texte ne montre aucun {@code \}{@code u000D}, et le JSON, que REST et MCP projettent de la même
 * structure publique, ne contient aucun CR.
 */
class ContextLineEndingsCliTest {

    @TempDir
    Path temporary;

    private String previousHome;

    @BeforeEach
    void isolateHome() {
        previousHome = System.getProperty(NexusPaths.HOME_PROPERTY);
        System.setProperty(NexusPaths.HOME_PROPERTY, temporary.resolve("home").toString());
    }

    @AfterEach
    void restoreHome() {
        if (previousHome == null) {
            System.clearProperty(NexusPaths.HOME_PROPERTY);
        } else {
            System.setProperty(NexusPaths.HOME_PROPERTY, previousHome);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void contextFragmentsCarryNoCarriageReturn(String lineEnding) throws Exception {
        Path root = temporary.resolve("project");
        Path sources = Files.createDirectories(root.resolve("src/main/java/demo"));
        Files.writeString(sources.resolve("OrderService.java"), """
                package demo;

                public class OrderService {
                    public String process(String order) {
                        return order;
                    }
                }
                """.replace("\n", lineEnding));
        Files.writeString(root.resolve("AGENTS.md"), """
                # Règles

                OrderService traite chaque commande.
                """.replace("\n", lineEnding));
        Path skill = Files.createDirectories(root.resolve(".claude/skills/order-service"));
        Files.writeString(skill.resolve("SKILL.md"), """
                ---
                name: order-service
                description: OrderService process order
                ---
                # OrderService

                Traiter la commande.
                """.replace("\n", lineEnding));
        cli("project", "add", root.toString(), "demo");
        cli("index", "demo");

        String text = cli("context", "demo", "OrderService process order");
        String json = cli("--json", "context", "demo", "OrderService process order");

        assertFalse(text.contains("\\u000D"), text);
        JsonNode items = new ObjectMapper().readTree(json).get("items");
        assertEquals(Set.of("INSTRUCTION", "SKILL", "SYMBOL"),
                items.findValuesAsText("type").stream().collect(Collectors.toSet()), json);
        for (JsonNode item : items) {
            String content = item.get("content").asText();
            assertFalse(content.contains("\r"), () -> item.get("path").asText() + " : CR dans le contenu");
            assertTrue(content.contains("\n"), content);
        }
    }

    private String cli(String... arguments) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int code;
        try (PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
            code = NexusCli.execute(arguments, new ByteArrayInputStream(new byte[0]), out, err);
        }
        assertEquals(NexusCli.EXIT_SUCCESS, code, errors.toString(StandardCharsets.UTF_8));
        return output.toString(StandardCharsets.UTF_8);
    }
}
