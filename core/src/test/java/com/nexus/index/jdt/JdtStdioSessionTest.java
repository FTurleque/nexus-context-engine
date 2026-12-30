package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Session face à un vrai processus : un serveur qui ne lit plus, et un serveur qui a lancé un autre processus. */
class JdtStdioSessionTest {

    private static final Duration SAFETY_NET = Duration.ofSeconds(60);
    /** Dépasse le tampon d'un tube sous Windows comme sous Linux : l'écriture bloque si personne ne lit. */
    private static final int MORE_THAN_A_PIPE = 4 * 1024 * 1024;

    @TempDir
    Path temporaryDirectory;

    @Test
    void aServerThatStopsReadingFailsWithinTheTimeout() throws Exception {
        Process process = fakeServer("silent");
        try (JdtStdioSession session = session(process, Duration.ofSeconds(1))) {
            var params = new ObjectMapper().createObjectNode().put("text", "x".repeat(MORE_THAN_A_PIPE));

            IOException notified = assertTimeoutPreemptively(SAFETY_NET, () -> assertThrows(
                    IOException.class, () -> session.notify("textDocument/didOpen", params)));
            IOException requested = assertTimeoutPreemptively(SAFETY_NET, () -> assertThrows(
                    IOException.class, () -> session.request("test/request", params)));

            assertTrue(notified.getMessage().startsWith("Délai JDT LS dépassé"), notified.getMessage());
            assertTrue(requested.getMessage().startsWith("Délai JDT LS dépassé"), requested.getMessage());
            assertTimeoutPreemptively(SAFETY_NET, session::close);
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        } finally {
            process.destroyForcibly();
        }
    }

    /** Fermer l'entrée du serveur attendrait l'écriture bloquée, sans fin s'il ignore aussi SIGTERM. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aServerThatStopsReadingAndIgnoresTerminationIsKilled() throws Exception {
        Process process = new ProcessBuilder(
                "/bin/sh", "-c", "trap '' TERM; echo pret >&2; while :; do sleep 1; done").start();
        try {
            assertEquals('p', process.getErrorStream().read());
            JdtStdioSession session = session(process, Duration.ofSeconds(1));
            var params = new ObjectMapper().createObjectNode().put("text", "x".repeat(MORE_THAN_A_PIPE));
            assertThrows(IOException.class, () -> session.notify("textDocument/didOpen", params));

            assertTimeoutPreemptively(SAFETY_NET, session::close);

            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        } finally {
            process.toHandle().destroyForcibly();
        }
    }

    @Test
    void writingAfterTheSessionIsClosedIsAnInputOutputFailure() throws Exception {
        Process process = fakeServer("silent");
        try {
            JdtStdioSession session = session(process, Duration.ofSeconds(1));
            session.close();

            assertThrows(IOException.class, () -> session.notify("exit", null));
        } finally {
            process.destroyForcibly();
        }
    }

    /** Un numéro de processus réemployé rattache au serveur un processus plus ancien, qui n'est pas à nous. */
    @Test
    void onlyProcessesStartedSinceTheServerAreItsDescendants() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        ProcessHandle older = new FakeProcessHandle(start.minusMillis(1), () -> { });
        ProcessHandle same = new FakeProcessHandle(start, () -> { });
        ProcessHandle younger = new FakeProcessHandle(start.plusMillis(1), () -> { });
        ProcessHandle undated = new FakeProcessHandle(null, () -> { });

        assertEquals(List.of(same, younger),
                JdtStdioSession.startedSince(start, Stream.of(older, same, younger, undated)));
        assertEquals(List.of(), JdtStdioSession.startedSince(null, Stream.of(older, same, younger, undated)));
    }

    @Test
    void theDescendantsOfAServerThatEndsWhileTheyAreListedAreIgnored() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        ProcessHandle younger = new FakeProcessHandle(start.plusMillis(1), () -> { });
        for (boolean ends : new boolean[] {false, true}) {
            ProcessHandle server = new FakeProcessHandle(start, () -> { }) {
                @Override
                public Stream<ProcessHandle> descendants() {
                    if (ends) {
                        destroy();
                    }
                    return Stream.of(younger);
                }
            };
            assertEquals(ends ? List.of() : List.of(younger), JdtStdioSession.descendants(server, start));
        }
    }

    @Test
    void closingTheSessionEndsTheProcessesStartedByTheServer() throws Exception {
        assertDescendantEnds("parent", JdtStdioSession::close);
    }

    /** Une trame illisible termine le serveur sans attendre la fermeture de la session. */
    @Test
    void anUnreadableFrameEndsTheProcessesStartedByTheServer() throws Exception {
        assertDescendantEnds("parent-then-invalid", session -> { });
    }

    private void assertDescendantEnds(String mode, java.util.function.Consumer<JdtStdioSession> end) throws Exception {
        Path pidFile = temporaryDirectory.resolve(mode + ".pid");
        Process process = fakeServer(mode, pidFile.toString());
        ProcessHandle descendant = null;
        try (JdtStdioSession session = session(process, Duration.ofSeconds(1))) {
            descendant = awaitDescendant(pidFile);
            assertTrue(descendant.isAlive());
            Files.createFile(temporaryDirectory.resolve(mode + ".pid.seen"));

            end.accept(session);

            descendant.onExit().get(30, TimeUnit.SECONDS);
            assertFalse(descendant.isAlive());
        } finally {
            if (descendant != null) {
                descendant.destroyForcibly();
            }
            process.destroyForcibly();
        }
    }

    private static ProcessHandle awaitDescendant(Path pidFile) throws Exception {
        long deadline = System.nanoTime() + SAFETY_NET.toNanos();
        while (!Files.exists(pidFile)) {
            assertTrue(System.nanoTime() < deadline, "le processus descendant n'a pas démarré");
            Thread.sleep(20L);
        }
        return ProcessHandle.of(Long.parseLong(Files.readString(pidFile))).orElseThrow();
    }

    private JdtStdioSession session(Process process, Duration timeout) {
        return new JdtStdioSession(JdtProviders.configuration(
                temporaryDirectory.resolve("jdtls"), temporaryDirectory.resolve("workspaces"), "java", timeout, 20),
                temporaryDirectory, process);
    }

    private static Process fakeServer(String... arguments) throws IOException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), FakeServer.class.getName()));
        command.addAll(Arrays.asList(arguments));
        return new ProcessBuilder(command).start();
    }

    /** Processus lancé par ces tests ; il ne répond jamais et se termine seul après deux minutes. */
    static final class FakeServer {

        private FakeServer() {
        }

        public static void main(String[] arguments) throws Exception {
            if (arguments.length == 2) {
                Path pidFile = Path.of(arguments[1]);
                Process descendant = fakeServer("silent");
                Path written = Files.writeString(
                        pidFile.resolveSibling(pidFile.getFileName() + ".tmp"), Long.toString(descendant.pid()));
                Files.move(written, pidFile);
                if ("parent-then-invalid".equals(arguments[0])) {
                    while (!Files.exists(pidFile.resolveSibling(pidFile.getFileName() + ".seen"))) {
                        Thread.sleep(20L);
                    }
                    System.out.print("Content-Length: invalide\r\n\r\n");
                    System.out.flush();
                }
            }
            Thread.sleep(TimeUnit.MINUTES.toMillis(2));
        }
    }
}
