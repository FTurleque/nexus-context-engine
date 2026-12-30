package com.nexus.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpServerTransport;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Mono;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NexusMcpServerLifecycleTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void exitsCleanlyWhenStdinReachesEof() throws Exception {
        Path nexusHome = temporaryDirectory.resolve("nexus-home");
        Process process = new ProcessBuilder(
                javaExecutable(),
                "--enable-native-access=ALL-UNNAMED",
                "-Dnexus.home=" + nexusHome.toAbsolutePath(),
                "-cp",
                System.getProperty("java.class.path"),
                NexusMcpServer.class.getName())
                .redirectError(ProcessBuilder.Redirect.PIPE)
                .start();
        try {
            process.getOutputStream().close();
            boolean exited = process.waitFor(10, TimeUnit.SECONDS);
            if (!exited) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(exited, () -> "MCP server did not stop after stdin EOF. stderr=" + stderr);
            assertEquals(0, process.exitValue(), () -> "MCP server EOF shutdown failed. stderr=" + stderr);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /**
     * Capacité OpenSpec {@code operational-logging} : avec {@code NEXUS_LOG_LEVEL=DEBUG}, une session
     * réelle garde stdout réservé au JSON-RPC ; les enregistrements de debug vont sur stderr.
     */
    @Test
    void debugLevelKeepsStdoutReservedForJsonRpcAndWritesLogRecordsToStderr() throws Exception {
        Session session = runSession("nexus-home-debug", "DEBUG");

        assertTrue(session.stderr().stream().anyMatch(line -> line.startsWith("FINE:")),
                () -> "aucun enregistrement de debug sur stderr : " + session.stderr());
        // Message d'une dépendance : le SDK MCP journalise par SLF4J ; le fournisseur le rend sur stderr.
        assertTrue(session.stderr().stream().anyMatch(line -> line.contains("io.modelcontextprotocol.")),
                () -> "aucun enregistrement du SDK MCP sur stderr : " + session.stderr());
        assertFalse(session.stderr().stream().anyMatch(line -> line.contains("No SLF4J providers were found")),
                () -> "le repli NOP de SLF4J est actif : " + session.stderr());
    }

    /**
     * Capacité OpenSpec {@code operational-logging} : sans {@code NEXUS_LOG_LEVEL}, le fonctionnement nominal
     * (initialize, appel d'outil) n'écrit aucune ligne de journal {@code INFO} du SDK MCP, ni sur stdout ni
     * sur stderr : les clients et les scripts d'installation qui capturent stderr n'y trouvent que du JSON-RPC.
     */
    @Test
    void defaultLevelWritesNoInfoLogLineWhileServingInitialize() throws Exception {
        Session session = runSession("nexus-home-default", null);

        // Le smoke MCP de l'installateur Windows exige un stderr vide : aucune ligne, INFO ou autre.
        assertTrue(session.stderr().isEmpty(),
                () -> "stderr non vide avec la configuration par défaut : " + session.stderr());
        assertTrue(session.stdout().stream().noneMatch(line -> line.contains("INFO:")),
                () -> "ligne de journal sur stdout : " + session.stdout());
    }

    /** Le message brut passe par le lecteur JSON du SDK : la dernière valeur d'une clé répétée est comparée. */
    @Test
    void theLastValueOfARepeatedKeyIsCompared() throws Exception {
        String context = "{\"tokenBudget\":%s,\"project\":{\"id\":\"a\"},\"items\":[]}";

        Session session = runSession("nexus-home-repeated", null, "{\"jsonrpc\":\"2.0\",\"id\":3,"
                + "\"method\":\"tools/call\",\"params\":{\"name\":\"compare_contexts\",\"arguments\":{\"before\":"
                + context.formatted("901") + ",\"after\":"
                + context.formatted("\"FAKE1\",\"tokenBudget\":902") + "}}}");

        JsonNode result = new ObjectMapper().readTree(session.stdout().getLast()).path("result");
        assertFalse(result.path("isError").asBoolean(), result::toString);
        JsonNode comparison = new ObjectMapper().readTree(result.path("content").path(0).path("text").asText());
        assertEquals(902, comparison.path("after").path("tokenBudget").asInt(), result::toString);
    }

    /**
     * Une trame que le lecteur JSON du SDK refuse arrêtait la lecture de l'entrée sans arrêter le processus :
     * elle reçoit une erreur JSON-RPC, et la requête suivante est servie.
     */
    @Test
    void aFrameRefusedByTheJsonReaderIsAnsweredAndTheNextRequestIsServed() throws Exception {
        Session session = runSession("nexus-home-refused", null,
                listProjects(3, nested(MAX_DEPTH)),
                listProjects(4, nested(MAX_DEPTH + 1)),
                listProjects(5, "{\"" + "k".repeat(MAX_NAME) + "\":1}"),
                listProjects(6, "{\"" + "k".repeat(MAX_NAME + 1) + "\":1}"),
                listProjects(7, "NaN"),
                "{\"jsonrpc\":\"2.0\",\"id\":8,\"params\":{}}",
                "{\"jsonrpc\":\"2.0\",\"id\":\"9\",",
                "{\"jsonrpc\":\"2.0\",\r\"id\":10,\"method\":\"tools/list\"}\r",
                listProjects(11, "{}"),
                "pas du JSON\n" + listProjects(12, "{}"));

        assertEquals(0, errorCode(session, 3));
        assertEquals(-32700, errorCode(session, 4));
        assertEquals(0, errorCode(session, 5));
        assertEquals(-32700, errorCode(session, 6));
        assertEquals(-32700, errorCode(session, 7));
        assertEquals(-32600, errorCode(session, 8));
        assertEquals(-32700, errorCode(session, 9));
        assertEquals(0, errorCode(session, 10));
        assertEquals(0, errorCode(session, 11));
        List<String> refusals = session.stderr().stream().filter(line -> line.contains("Trame refusée")).toList();
        assertEquals(0, errorCode(session, 12));
        assertEquals(6, refusals.size(), () -> "diagnostics attendus sur stderr : " + refusals);
        // Le SDK, lui, cite la clé de la requête acceptée quand le schéma de l'outil la refuse.
        assertTrue(refusals.stream().noneMatch(line -> line.contains("kkk")), () -> "trame citée : " + refusals);
    }

    /** MCP interdit une réponse sans identifiant : une trame dont il ne se lit pas est seulement journalisée. */
    @Test
    void aFrameWithoutAReadableIdentifierIsRefusedWithoutAnswer() {
        List<McpSchema.JSONRPCMessage> answers = new ArrayList<>();
        McpFrameGate gate = new McpFrameGate();
        gate.answerThrough(new McpServerTransport() {
            @Override
            public Mono<Void> sendMessage(McpSchema.JSONRPCMessage message) {
                return Mono.fromRunnable(() -> answers.add(message));
            }

            @Override
            public <T> T unmarshalFrom(Object data, TypeRef<T> type) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Mono<Void> closeGracefully() {
                return Mono.empty();
            }
        });

        for (String frame : List.of("", "null", "[]", "{\"params\":NaN,\"id\":1}", "{\"id\":{}}", "{\"id\":true}")) {
            assertFalse(gate.test(frame.getBytes(StandardCharsets.UTF_8)), frame);
        }
        assertEquals(List.of(), answers);
        assertFalse(gate.test("{\"id\":1}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, answers.size());
    }

    /** Aucune exception ne sort de la porte : la lecture de l'entrée s'arrêterait sans arrêter le processus. */
    @Test
    void aFailureWhileAnsweringDoesNotEscapeTheGate() {
        McpFrameGate gate = new McpFrameGate();

        assertFalse(gate.test("{\"id\":1}".getBytes(StandardCharsets.UTF_8)), "aucun transport n'est encore fourni");
    }

    /** La borne de trame ferme la session au premier octet de trop, et le processus s'arrête. */
    @Test
    void aFrameAtTheByteLimitIsServedAndOneMoreByteEndsTheProcess() throws Exception {
        String call = listProjects(3, "{}");
        Session session = runSession("nexus-home-limit", null,
                call + " ".repeat(McpStdioInputStream.DEFAULT_MAX_FRAME_BYTES - call.length()));
        assertEquals(0, errorCode(session, 3));

        Session over = runToTheEnd("nexus-home-over", true,
                " ".repeat(McpStdioInputStream.DEFAULT_MAX_FRAME_BYTES + 1));
        assertTrue(over.stderr().stream().anyMatch(line -> line.contains(
                        "Message MCP STDIO trop volumineux (maximum 1048576 octets par trame)")),
                () -> "diagnostic attendu sur stderr : " + over.stderr());
    }

    /** Une requête reçue avant {@code initialize} attend sans fin dans le SDK : elle ne retient pas le processus. */
    @RepeatedTest(3)
    void aRequestSentBeforeInitializeDoesNotKeepTheProcessAlive() throws Exception {
        String ping = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}";
        runToTheEnd("nexus-home-early-eof", false, ping, null);
        runToTheEnd("nexus-home-early-over", false, ping,
                " ".repeat(McpStdioInputStream.DEFAULT_MAX_FRAME_BYTES + 1));
    }

    /** Un client peut fermer l'entrée aussitôt sa requête envoyée : la réponse est une course, d'où la répétition. */
    @RepeatedTest(6)
    void theAnswerIsWrittenWhenTheInputEndsRightAfterTheRequest() throws Exception {
        assertEquals(0, errorCode(runToTheEnd("nexus-home-eof", false, INITIALIZE, null), 1));
        assertEquals(-32600, errorCode(
                runToTheEnd("nexus-home-eof", false, "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":[\"x\"]}", null), 7));
        Session calling = runToTheEnd("nexus-home-eof", false, INITIALIZE
                + "\n{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n" + listProjects(2, "{}"), null);
        assertEquals(0, errorCode(calling, 1));
        assertEquals(0, errorCode(calling, 2));
    }

    /** Le SDK n'admet qu'un identifiant de 64 bits : au-delà, le serveur restait vivant et muet. */
    @Test
    void anIdentifierBeyondSixtyFourBitsIsRefusedAndTheNextRequestIsServed() throws Exception {
        String ping = "{\"jsonrpc\":\"2.0\",\"id\":%s,\"method\":%s}";
        String beyond = "9223372036854775808";
        Session session = runSession("nexus-home-long", null,
                ping.formatted(Long.MAX_VALUE, "\"ping\"") + "\n"
                        + ping.formatted(Long.MAX_VALUE, "NaN") + "\n"
                        + ping.formatted(beyond, "\"ping\"") + "\n"
                        + ping.formatted(beyond, "NaN") + "\n"
                        + ping.formatted("9".repeat(1_000), "\"ping\"") + "\n"
                        + listProjects(3, "{}"));

        assertEquals(0, errorCode(session, 3));
        List<String> atTheLimit = session.stdout().stream()
                .filter(line -> line.contains("\"id\":" + Long.MAX_VALUE)).toList();
        assertEquals(2, atTheLimit.size(), session.stdout()::toString);
        assertEquals(1, atTheLimit.stream().filter(line -> line.contains("-32700")).count(), atTheLimit::toString);
        assertEquals(4, session.stderr().stream().filter(line -> line.contains("Trame refusée")).count(),
                session.stderr()::toString);
    }

    /** Une ligne blanche ne se journalise pas, et un flot de trames refusées n'inonde pas stderr. */
    @Test
    void blankLinesAreSilentAndRepeatedRefusalsStopBeingLogged() throws Exception {
        Session session = runSession("nexus-home-flood", null,
                " \n\r\n".repeat(1_000) + "{\n".repeat(McpFrameGate.MAX_LOGGED_REFUSALS) + listProjects(3, "{}"),
                "{\n".repeat(1_000) + listProjects(4, "{}"));

        assertEquals(0, errorCode(session, 4));
        List<String> refusals = session.stderr().stream().filter(line -> line.contains("Trame refusée")).toList();
        assertEquals(McpFrameGate.MAX_LOGGED_REFUSALS, refusals.size());
        assertEquals(1, session.stderr().stream().filter(line -> line.contains("ne sont plus journalisés")).count(),
                session.stderr()::toString);
    }

    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
            + "\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
            + "\"clientInfo\":{\"name\":\"lifecycle-test\",\"version\":\"1\"}}}";

    /** Bornes du lecteur JSON (Jackson) : profondeur et longueur d'un nom de clé. */
    private static final int MAX_DEPTH = 1_000;
    private static final int MAX_NAME = 50_000;

    private static String listProjects(int id, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{"
                + "\"name\":\"list_projects\",\"arguments\":" + arguments + "}}";
    }

    /** Arguments dont la profondeur totale, message et {@code params} compris, vaut {@code depth}. */
    private static String nested(int depth) {
        int arrays = depth - 3;
        return "{\"a\":" + "[".repeat(arrays) + "]".repeat(arrays) + "}";
    }

    /** Code d'erreur JSON-RPC de la réponse {@code id}, 0 si elle porte un résultat. */
    private static int errorCode(Session session, int id) throws Exception {
        ObjectMapper json = new ObjectMapper();
        for (String line : session.stdout()) {
            JsonNode message = json.readTree(line);
            if (message.path("id").asInt(-1) == id) {
                assertTrue(message.has("result") || message.has("error"), line);
                return message.path("error").path("code").asInt();
            }
        }
        throw new AssertionError("Pas de réponse " + id + " : " + session.stdout());
    }

    private record Session(List<String> stdout, List<String> stderr) {
    }

    /** Lance le serveur, joue initialize puis un appel d'outil, ferme stdin et vérifie que stdout est du JSON-RPC. */
    private Session runSession(String homeName, String logLevel, String... calls) throws Exception {
        try (Server server = new Server(temporaryDirectory.resolve(homeName), logLevel)) {
            server.initialize();
            for (int call = 0; call < calls.length; call++) {
                server.send(calls[call]);
                server.awaitResponse(3 + call);
            }
            server.closeInput();
            return server.awaitEnd();
        }
    }

    /** Envoie {@code frames} sans attendre de réponse ({@code null} ferme stdin) et exige la fin du processus. */
    private Session runToTheEnd(String homeName, boolean initialized, String... frames) throws Exception {
        try (Server server = new Server(temporaryDirectory.resolve(homeName), null)) {
            if (initialized) {
                server.initialize();
            }
            for (String frame : frames) {
                if (frame == null) {
                    server.closeInput();
                } else {
                    server.send(frame);
                }
            }
            return server.awaitEnd();
        }
    }

    /** Vrai serveur dans son processus, dont les deux sorties sont lues au fil de l'eau. */
    private static final class Server implements AutoCloseable {
        private final Process process;
        private final List<String> stdout = new CopyOnWriteArrayList<>();
        private final List<String> stderr = new CopyOnWriteArrayList<>();
        private final BlockingQueue<String> stdoutArrivals = new LinkedBlockingQueue<>();
        private final Thread outReader;
        private final Thread errReader;

        private Server(Path nexusHome, String logLevel) throws java.io.IOException {
            ProcessBuilder builder = new ProcessBuilder(
                    javaExecutable(),
                    "--enable-native-access=ALL-UNNAMED",
                    "-Dnexus.home=" + nexusHome.toAbsolutePath(),
                    "-Duser.language=en",
                    "-Duser.country=US",
                    "-Dstdout.encoding=UTF-8",
                    "-Dstderr.encoding=UTF-8",
                    "-cp",
                    System.getProperty("java.class.path"),
                    NexusMcpServer.class.getName());
            builder.environment().remove("NEXUS_LOG_LEVEL");
            if (logLevel != null) {
                builder.environment().put("NEXUS_LOG_LEVEL", logLevel);
            }
            process = builder.start();
            outReader = reader(process.getInputStream(), stdout, stdoutArrivals);
            errReader = reader(process.getErrorStream(), stderr, null);
        }

        private void initialize() throws Exception {
            send(INITIALIZE);
            awaitResponse(1);
            send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            send(listProjects(2, "{}"));
            awaitResponse(2);
        }

        private void send(String message) throws java.io.IOException {
            process.getOutputStream().write((message + "\n").getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().flush();
        }

        private void awaitResponse(int id) throws Exception {
            NexusMcpServerLifecycleTest.awaitResponse(stdout, stdoutArrivals, id);
        }

        private void closeInput() throws java.io.IOException {
            process.getOutputStream().close();
        }

        private Session awaitEnd() throws Exception {
            boolean exited = process.waitFor(30, TimeUnit.SECONDS);
            if (!exited) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            outReader.join(5_000);
            errReader.join(5_000);
            assertTrue(exited, () -> "le serveur MCP ne s'est pas arrêté. stderr=" + stderr);
            assertEquals(0, process.exitValue(), () -> "stderr=" + stderr);
            ObjectMapper json = new ObjectMapper();
            for (String line : new ArrayList<>(stdout)) {
                JsonNode message = json.readTree(line);
                assertEquals("2.0", message.path("jsonrpc").asText(), () -> "stdout n'est pas du JSON-RPC : " + line);
            }
            return new Session(stdout, stderr);
        }

        @Override
        public void close() {
            process.destroyForcibly();
        }
    }

    private static Thread reader(java.io.InputStream stream, List<String> lines, BlockingQueue<String> arrivals) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                    if (arrivals != null) {
                        arrivals.add(line);
                    }
                }
            } catch (java.io.IOException ignored) {
                // flux fermé avec le processus
            }
        }, "mcp-lifecycle-reader");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /** Attend la réponse JSON-RPC {@code id} en bloquant sur la file des lignes reçues, jusqu'à 30 secondes. */
    private static void awaitResponse(List<String> stdout, BlockingQueue<String> arrivals, int id) throws Exception {
        ObjectMapper json = new ObjectMapper();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        long remaining = deadline - System.nanoTime();
        while (remaining > 0) {
            String line = arrivals.poll(remaining, TimeUnit.NANOSECONDS);
            if (line != null && json.readTree(line).path("id").asInt(-1) == id) {
                return;
            }
            remaining = deadline - System.nanoTime();
        }
        throw new AssertionError("Pas de réponse JSON-RPC " + id + " : " + stdout);
    }

    private static String javaExecutable() {
        String executable = System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toString();
    }
}
