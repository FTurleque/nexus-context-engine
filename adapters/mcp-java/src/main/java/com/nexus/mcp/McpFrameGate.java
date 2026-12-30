package com.nexus.mcp;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpServerTransport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Refuse une trame que le SDK ne saurait pas lire : il cesserait de lire l'entrée sans arrêter le processus.
 * L'essai emploie sa méthode et son mapper ; la réponse part par son transport, seul à écrire sur stdout (ARCH-0075).
 */
final class McpFrameGate implements Predicate<byte[]> {

    static final String UNREADABLE_FRAME = "Trame refusée : JSON illisible ou hors des limites du lecteur";
    static final String INVALID_MESSAGE = "Trame refusée : message JSON-RPC invalide";

    /** Un client en boucle remplirait stderr. */
    static final int MAX_LOGGED_REFUSALS = 20;

    static final long GRACE_SECONDS = 5L;

    private static final JsonFactory JSON = new JsonFactory();
    private static final System.Logger LOGGER = System.getLogger(McpFrameGate.class.getName());

    /** Donné au SDK, qui l'appelle pour chaque réponse une fois décidé à l'écrire. */
    final McpJsonMapper sdkMapper = new JacksonMcpJsonMapper(new ObjectMapper() {
        @Override
        public String writeValueAsString(Object value) throws JsonProcessingException {
            if (value instanceof McpSchema.JSONRPCResponse) {
                answers.release();
            }
            return super.writeValueAsString(value);
        }
    });
    private final Semaphore answers = new Semaphore(0);
    // Lus et modifiés par le seul fil de lecture.
    private int requests;
    private int refusals;
    private volatile McpServerTransport transport;

    /** Avant d'annoncer la fin de l'entrée au SDK, qui n'écrit ensuite plus de réponse. */
    void awaitAnswers() {
        try {
            if (!answers.tryAcquire(requests, GRACE_SECONDS, TimeUnit.SECONDS)) {
                LOGGER.log(System.Logger.Level.DEBUG, "Requête sans réponse à la fin de l'entrée");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    void answerThrough(McpServerTransport sessionTransport) {
        transport = Objects.requireNonNull(sessionTransport, "sessionTransport");
    }

    /** Aucune exception n'en sort : elle arrêterait la lecture de l'entrée. */
    @Override
    public boolean test(byte[] frame) {
        String text = new String(frame, StandardCharsets.UTF_8);
        if (text.isBlank()) {
            return false;
        }
        try {
            if (McpSchema.deserializeJsonRpcMessage(sdkMapper, text) instanceof McpSchema.JSONRPCRequest) {
                requests++;
            }
            return true;
        } catch (IOException unreadable) {
            refuse(frame, McpSchema.ErrorCodes.PARSE_ERROR, UNREADABLE_FRAME);
        } catch (RuntimeException invalid) {
            refuse(frame, McpSchema.ErrorCodes.INVALID_REQUEST, INVALID_MESSAGE);
        }
        return false;
    }

    private void refuse(byte[] frame, int code, String message) {
        // Sans le message du lecteur, qui peut citer la trame.
        if (refusals < MAX_LOGGED_REFUSALS) {
            refusals++;
            LOGGER.log(System.Logger.Level.WARNING, "{0} ({1} octets){2}", message, frame.length,
                    refusals == MAX_LOGGED_REFUSALS ? " ; les refus suivants ne sont plus journalisés" : "");
        }
        try {
            Object id = requestId(frame);
            if (id != null) { // MCP interdit une réponse sans identifiant.
                requests++;
                transport.sendMessage(McpSchema.JSONRPCResponse.error(
                                id, new McpSchema.JSONRPCResponse.JSONRPCError(code, message, null)))
                        .subscribe(sent -> { }, McpFrameGate::reportUnsent);
            }
        } catch (RuntimeException failure) {
            reportUnsent(failure);
        }
    }

    private static void reportUnsent(Throwable failure) {
        LOGGER.log(System.Logger.Level.ERROR, "Réponse à une trame refusée non envoyée", failure);
    }

    private static Object requestId(byte[] frame) {
        try (JsonParser parser = JSON.createParser(frame)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return null;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                boolean id = "id".equals(parser.currentName());
                JsonToken value = parser.nextToken();
                if (id) {
                    return switch (value) {
                        case VALUE_STRING -> parser.getText();
                        case VALUE_NUMBER_INT -> parser.getNumberType() == JsonParser.NumberType.BIG_INTEGER
                                ? null // Le SDK n'admet qu'un entier de 64 bits.
                                : parser.getNumberValue();
                        case null, default -> null;
                    };
                }
                parser.skipChildren();
            }
        } catch (IOException unreadable) {
            // L'identifiant suit la rupture.
        }
        return null;
    }
}
