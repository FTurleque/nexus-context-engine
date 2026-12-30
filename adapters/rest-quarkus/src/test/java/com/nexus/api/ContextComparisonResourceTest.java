package com.nexus.api;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** {@code POST /api/v1/context/compare} sur l'application démarrée, avec des projets absents du registre. */
@QuarkusTest
class ContextComparisonResourceTest {

    private static final int MAX_BODY_BYTES = 1_048_576;
    private static final String CONTEXT = read("context.json");
    private static final String FEDERATED = read("federated-context.json");

    @Test
    void aProjectAbsentFromTheRegistryIsComparedAndNothingIsRegistered() {
        String projects = given().when().get("/api/v1/projects").then().statusCode(200).extract().asString();

        compare(body(CONTEXT, CONTEXT.replace("\"tokenBudget\":901", "\"tokenBudget\":902"))).statusCode(200)
                .body("changed", equalTo(true)).body("after.tokenBudget", equalTo(902));

        assertEquals(projects, given().when().get("/api/v1/projects").then().extract().asString());
    }

    @Test
    void anInvalidRequestIsABadRequestThatRepeatsNothing() {
        String search = "{\"project\":{\"id\":\"FAKE1\"},\"query\":\"FAKE1\",\"results\":[]}";
        String item = "\"items\":[{\"type\":\"FILE\",\"path\":\"%s\",\"score\":%s}]";
        for (String invalid : List.of(
                "", "null", "{}", body(CONTEXT, "null"), body(CONTEXT, "\"FAKE1\""),
                body(CONTEXT, search), body(CONTEXT, FEDERATED),
                body(CONTEXT, CONTEXT.replace("\"items\":[]", item.formatted("a.md", "\"FAKE1\""))),
                body(CONTEXT, CONTEXT.replace("\"items\":[]", item.formatted("a.md", "1e400"))),
                body(CONTEXT, CONTEXT.replace("\"items\":[]", item.formatted("/home/user/FAKE1.java", "1"))))) {
            String answer = compare(invalid).statusCode(400).body("error", equalTo("bad_request")).extract().asString();
            assertFalse(answer.contains("FAKE1") || answer.contains("/home"), answer);
        }
    }

    /** Refus de la lecture JSON elle-même, commun à tous les endpoints : il peut n'avoir aucun corps. */
    @Test
    void aBodyThatCannotBeReadIsABadRequestThatRepeatsNothing() {
        for (String unreadable : List.of("[]", "{\"before\":{\"FAKE1\":",
                body(CONTEXT, "[".repeat(5_000) + "\"FAKE1\"" + "]".repeat(5_000)))) {
            String answer = compare(unreadable).statusCode(400).extract().asString();
            assertFalse(answer.contains("FAKE1"), answer);
        }
        compare("{\"before\":" + CONTEXT + ",\"after\":" + CONTEXT + ",\"explain\":true}").statusCode(400);
    }

    @Test
    void theLastValueOfARepeatedKeyWins() {
        String repeated = CONTEXT.replace("\"tokenBudget\":901", "\"tokenBudget\":\"FAKE1\",\"tokenBudget\":902");

        compare(body(CONTEXT, repeated)).statusCode(200).body("after.tokenBudget", equalTo(902));
    }

    @Test
    void theBodyIsAcceptedAtTheTransportBoundAndRefusedBeyond() throws IOException {
        String body = body(CONTEXT, CONTEXT);
        String padding = " ".repeat(MAX_BODY_BYTES - body.getBytes(StandardCharsets.UTF_8).length);

        compare(padding + body).statusCode(200).body("changed", equalTo(false));
        assertEquals("HTTP/1.1 413 Request Entity Too Large", statusOfAnAnnouncedBody(MAX_BODY_BYTES + 1));
    }

    @Test
    void theConfiguredTokenIsRequired() {
        String previous = System.getProperty(NexusRestSecurity.TOKEN_PROPERTY);
        System.setProperty(NexusRestSecurity.TOKEN_PROPERTY, NexusRestLoopbackTransportTokenTest.STRONG_TOKEN);
        try {
            compare(body(CONTEXT, CONTEXT)).statusCode(401);
        } finally {
            if (previous == null) {
                System.clearProperty(NexusRestSecurity.TOKEN_PROPERTY);
            } else {
                System.setProperty(NexusRestSecurity.TOKEN_PROPERTY, previous);
            }
        }
    }

    /** Le serveur refuse sur la longueur annoncée : envoyer aussi le corps échoue quand il ferme avant la fin. */
    private static String statusOfAnAnnouncedBody(int bytes) throws IOException {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), RestAssured.port)) {
            socket.setSoTimeout(20_000);
            socket.getOutputStream().write(("POST /api/v1/context/compare HTTP/1.1\r\nHost: localhost\r\n"
                    + "Content-Type: application/json\r\nContent-Length: " + bytes + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).readLine();
        }
    }

    private static ValidatableResponse compare(String body) {
        return given().contentType(ContentType.JSON).body(body.getBytes(StandardCharsets.UTF_8))
                .when().post("/api/v1/context/compare").then();
    }

    private static String body(String before, String after) {
        return "{\"before\":" + before + ",\"after\":" + after + "}";
    }

    private static String read(String name) {
        try {
            return Files.readString(Path.of("../../core/src/test/resources/exposure", name)).strip();
        } catch (IOException missing) {
            throw new java.io.UncheckedIOException(missing);
        }
    }
}
