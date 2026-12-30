package com.nexus.search.semantic.ollama;

import com.nexus.search.semantic.EmbeddingProviderTimeoutException;
import com.nexus.search.semantic.EmbeddingProviderUnavailableException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OllamaModelDigestTest {

    private static final String DIGEST = "0a".repeat(32);

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void readsTheDigestOfTheModelServedUnderTheConfiguredName() throws Exception {
        for (String[] names : new String[][] {
                {"qwen3-embedding:0.6b", "qwen3-embedding:0.6b"},
                {"qwen3-embedding", "qwen3-embedding:latest"},
                {"registry.ollama.ai/library/nomic", "nomic:latest"},
                {"equipe/Modele:v1", "equipe/modele:v1"}}) {
            serve(200, models("autre:latest", "ff".repeat(32), names[1], "sha256:" + DIGEST));

            assertEquals(Optional.of(DIGEST), provider(names[0]).modelDigest(), names[0]);
            server.stop(0);
        }
    }

    @Test
    void anAbsentModelOrAnUnreadableDigestGivesNothing() throws Exception {
        serve(200, models("autre:latest", DIGEST, "modele:v1", "pas-une-empreinte"));

        assertEquals(Optional.empty(), provider("modele:v2").modelDigest());
        assertEquals(Optional.empty(), provider("modele:v1").modelDigest());
    }

    @Test
    void aServerWithoutModelListGivesNothing() throws Exception {
        for (int status : new int[] {404, 405, 501}) {
            serve(status, "not found");

            assertEquals(Optional.empty(), provider("modele").modelDigest(), "HTTP " + status);
            server.stop(0);
        }
    }

    @Test
    void aBusyOrFailingServerIsUnavailable() throws Exception {
        for (int status : new int[] {301, 400, 401, 403, 408, 425, 429, 500, 503}) {
            serve(status, "indisponible");

            assertThrows(EmbeddingProviderUnavailableException.class, () -> provider("modele").modelDigest());
            server.stop(0);
        }
    }

    @Test
    void aStoppedServerIsUnavailable() throws Exception {
        serve(200, "{}");
        OllamaEmbeddingProvider provider = provider("modele");
        server.stop(0);

        assertThrows(EmbeddingProviderUnavailableException.class,
                () -> provider.modelDigest(Duration.ofSeconds(2)));
    }

    @Test
    void theLookupWaitsAtMostTenSecondsAndLessWhenAsked() throws Exception {
        serve(200, "{}");
        OllamaEmbeddingProvider patient = provider("modele", Duration.ofSeconds(120));

        assertEquals(Duration.ofSeconds(10), patient.lookupTimeout(Duration.ofSeconds(10)));
        assertEquals(Duration.ofSeconds(10), patient.lookupTimeout(Duration.ofSeconds(11)));
        assertEquals(Duration.ofSeconds(9), patient.lookupTimeout(Duration.ofSeconds(9)));
        assertEquals(Duration.ofSeconds(3), provider("modele", Duration.ofSeconds(3))
                .lookupTimeout(Duration.ofHours(1)));
        assertEquals(Duration.ofMillis(1), patient.lookupTimeout(Duration.ZERO));
    }

    @Test
    void aStalledModelListStopsAtTheShortenedWait() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/tags", exchange -> {
            try (exchange) {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            EmbeddingProviderTimeoutException failure = assertThrows(EmbeddingProviderTimeoutException.class,
                    () -> provider("modele").modelDigest(Duration.ofMillis(200)));

            assertTrue(failure.getMessage().contains("après 200 ms"), failure.getMessage());
        } finally {
            release.countDown();
        }
    }

    @Test
    void anUnreadableJsonIsAContractError() throws Exception {
        serve(200, "<html>");

        IOException failure = assertThrows(IOException.class, () -> provider("modele").modelDigest());
        assertTrue(failure.getMessage().contains("/api/tags"), failure.getMessage());
    }

    @Test
    void anAnswerWithoutModelListIsAContractError() throws Exception {
        serve(200, "{\"autre\":[]}");

        IOException failure = assertThrows(IOException.class, () -> provider("modele").modelDigest());
        assertTrue(failure.getMessage().contains("/api/tags"), failure.getMessage());
    }

    @Test
    void theModelListIsBoundedLikeAnEmbeddingAnswer() throws Exception {
        String body = models("autre:latest", DIGEST, "modele:latest", DIGEST);
        serve(200, body);
        int size = body.getBytes(StandardCharsets.UTF_8).length;

        assertEquals(Optional.of(DIGEST), provider("modele", size).modelDigest());
        IOException failure = assertThrows(IOException.class, () -> provider("modele", size - 1).modelDigest());
        assertTrue(failure.getMessage().contains("/api/tags exceeded"), failure.getMessage());
    }

    private static String models(String firstName, String firstDigest, String secondName, String secondDigest) {
        String entry = "{\"name\":\"%s\",\"digest\":\"%s\"}";
        return "{\"models\":[" + entry.formatted(firstName, firstDigest) + ","
                + entry.formatted(secondName, secondDigest) + "]}";
    }

    private void serve(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/tags", exchange -> {
            try (exchange) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }

    private OllamaEmbeddingProvider provider(String model) {
        return provider(model, OllamaEmbeddingProvider.DEFAULT_MAX_RESPONSE_BYTES);
    }

    private OllamaEmbeddingProvider provider(String model, Duration timeout) {
        return new OllamaEmbeddingProvider(URI.create("http://127.0.0.1:1"), model, 1, timeout);
    }

    private OllamaEmbeddingProvider provider(String model, int maxResponseBytes) {
        String host = server.getAddress().getAddress().getHostAddress();
        URI base = URI.create("http://" + (host.contains(":") ? "[" + host + "]" : host)
                + ":" + server.getAddress().getPort());
        return new OllamaEmbeddingProvider(java.net.http.HttpClient.newHttpClient(),
                new com.fasterxml.jackson.databind.ObjectMapper(), base, model, 1, Duration.ofSeconds(5),
                maxResponseBytes);
    }
}
