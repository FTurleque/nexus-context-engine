package com.nexus.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    private record Session(List<String> stdout, List<String> stderr) {
    }

    /** Lance le serveur, joue initialize puis un appel d'outil, ferme stdin et vérifie que stdout est du JSON-RPC. */
    private Session runSession(String homeName, String logLevel, String... calls) throws Exception {
        Path nexusHome = temporaryDirectory.resolve(homeName);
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
        Process process = builder.start();
        List<String> stdout = new CopyOnWriteArrayList<>();
        List<String> stderr = new CopyOnWriteArrayList<>();
        BlockingQueue<String> stdoutArrivals = new LinkedBlockingQueue<>();
        Thread outReader = reader(process.getInputStream(), stdout, stdoutArrivals);
        Thread errReader = reader(process.getErrorStream(), stderr, null);
        try {
            var input = process.getOutputStream();
            send(input, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
                    + "\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"lifecycle-test\",\"version\":\"1\"}}}");
            awaitResponse(stdout, stdoutArrivals, 1);
            send(input, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            send(input, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{"
                    + "\"name\":\"list_projects\",\"arguments\":{}}}");
            awaitResponse(stdout, stdoutArrivals, 2);
            for (int call = 0; call < calls.length; call++) {
                send(input, calls[call]);
                awaitResponse(stdout, stdoutArrivals, 3 + call);
            }
            input.close();
            boolean exited = process.waitFor(15, TimeUnit.SECONDS);
            if (!exited) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            outReader.join(5_000);
            errReader.join(5_000);
            assertTrue(exited, () -> "MCP server did not stop after stdin EOF. stderr=" + stderr);
            assertFalse(stdout.isEmpty());
            ObjectMapper json = new ObjectMapper();
            for (String line : new ArrayList<>(stdout)) {
                JsonNode message = json.readTree(line);
                assertEquals("2.0", message.path("jsonrpc").asText(), () -> "stdout n'est pas du JSON-RPC : " + line);
            }
            return new Session(stdout, stderr);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static void send(java.io.OutputStream input, String message) throws java.io.IOException {
        input.write((message + "\n").getBytes(StandardCharsets.UTF_8));
        input.flush();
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
