package com.nexus.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;
import java.util.Optional;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code operational-logging} : le niveau des journaux de la CLI et du serveur MCP
 * se règle par {@code NEXUS_LOG_LEVEL}. L'état {@code java.util.logging} est restauré après chaque test.
 */
class LogLevelConfigurationTest {

    private final Logger root = Logger.getLogger("");
    private Level previousRootLevel;
    private ConsoleHandler console;
    private Level previousConsoleLevel;

    @BeforeEach
    void installAConsoleHandlerOnTheRootLogger() {
        previousRootLevel = root.getLevel();
        console = new ConsoleHandler();
        previousConsoleLevel = console.getLevel();
        root.addHandler(console);
    }

    @AfterEach
    void restoreJavaUtilLogging() {
        root.removeHandler(console);
        console.setLevel(previousConsoleLevel);
        root.setLevel(previousRootLevel);
        Logger.getLogger("io.modelcontextprotocol").setLevel(null);
        Logger.getLogger("org.eclipse.jgit").setLevel(null);
        Logger.getLogger("reactor").setLevel(null);
    }

    @ParameterizedTest
    @CsvSource({
            "ALL,ALL", "TRACE,FINER", "DEBUG,FINE", "INFO,INFO", "WARNING,WARNING", "ERROR,SEVERE", "OFF,OFF",
            "debug,FINE", "Warning,WARNING", "error,SEVERE", " off ,OFF"})
    void aKnownLevelSetsTheRootLoggerAndTheConsoleHandlers(String value, String expected) {
        Optional<String> warning = LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", value));

        assertTrue(warning.isEmpty());
        assertEquals(Level.parse(expected), root.getLevel());
        assertEquals(Level.parse(expected), console.getLevel());
    }

    @Test
    void debugMakesFineRecordsLoggableWhileTheDefaultDoesNot() {
        root.setLevel(Level.INFO);
        assertFalse(Logger.getLogger("com.nexus.test").isLoggable(Level.FINE));

        LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "DEBUG"));

        assertTrue(Logger.getLogger("com.nexus.test").isLoggable(Level.FINE));
    }

    @Test
    void anUnknownValueKeepsTheDefaultLevelAndReturnsAFrenchWarning() {
        root.setLevel(Level.INFO);
        console.setLevel(Level.INFO);

        Optional<String> warning = LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "verbeux"));

        assertTrue(warning.isPresent());
        assertTrue(warning.get().contains("NEXUS_LOG_LEVEL"), warning.get());
        assertTrue(warning.get().contains("verbeux"), warning.get());
        assertTrue(warning.get().contains("ALL, TRACE, DEBUG, INFO, WARNING, ERROR, OFF"), warning.get());
        assertEquals(Level.INFO, root.getLevel());
        assertEquals(Level.INFO, console.getLevel());
    }

    @Test
    void controlCharactersOfAnUnknownValueNeverReachTheWarning() {
        Optional<String> warning = LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "a\nb\u001b[31m"));

        assertTrue(warning.isPresent());
        assertFalse(warning.get().contains("\n"));
        assertFalse(warning.get().contains("\u001b"));
    }

    @Test
    void anAbsentOrBlankVariableChangesNothing() {
        root.setLevel(Level.WARNING);
        console.setLevel(Level.WARNING);

        assertTrue(LogLevelConfiguration.apply(Map.of()).isEmpty());
        assertTrue(LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "  ")).isEmpty());

        assertEquals(Level.WARNING, root.getLevel());
        assertEquals(Level.WARNING, console.getLevel());
    }

    @Test
    void withoutTheVariableDependencyInfoLogsStayQuietAndWarningsStayVisible() {
        root.setLevel(Level.INFO);

        assertTrue(LogLevelConfiguration.apply(Map.of()).isEmpty());

        Logger sdk = Logger.getLogger("io.modelcontextprotocol.server.McpAsyncServer");
        Logger jgit = Logger.getLogger("org.eclipse.jgit.internal.storage.file.FileSnapshot");
        assertFalse(sdk.isLoggable(Level.INFO));
        assertTrue(sdk.isLoggable(Level.WARNING));
        assertFalse(jgit.isLoggable(Level.INFO));
        assertTrue(jgit.isLoggable(Level.WARNING));
        assertEquals(Level.INFO, root.getLevel());
        assertTrue(Logger.getLogger("com.nexus.test").isLoggable(Level.INFO));
    }

    @Test
    void reactorLogsStayQuietByDefaultToo() {
        root.setLevel(Level.INFO);

        LogLevelConfiguration.apply(Map.of());

        Logger reactor = Logger.getLogger("reactor.core.publisher.Operators");
        assertFalse(reactor.isLoggable(Level.INFO));
        assertTrue(reactor.isLoggable(Level.WARNING));
    }

    @Test
    void lineSeparatorsAndBidirectionalControlsOfAnUnknownValueNeverReachTheWarning() {
        Optional<String> warning = LogLevelConfiguration.apply(
                Map.of("NEXUS_LOG_LEVEL", "a\u2028b\u2029c\u202Ed\u2066e\u0085f"));

        assertTrue(warning.isPresent());
        for (String forbidden : new String[] {"\u2028", "\u2029", "\u202E", "\u2066", "\u0085"}) {
            assertFalse(warning.get().contains(forbidden), warning.get());
        }
        assertTrue(warning.get().contains("a?b?c?d?e?f"), warning.get());
    }

    @Test
    void anUnknownValueKeepsTheDependencyLogsQuietToo() {
        root.setLevel(Level.INFO);

        assertTrue(LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "verbeux")).isPresent());

        assertFalse(Logger.getLogger("io.modelcontextprotocol.server.McpAsyncServer").isLoggable(Level.INFO));
    }

    @Test
    void anExplicitLevelLiftsTheDependencyLimit() {
        root.setLevel(Level.WARNING);
        LogLevelConfiguration.apply(Map.of());
        Logger sdk = Logger.getLogger("io.modelcontextprotocol.server.McpAsyncServer");
        assertFalse(sdk.isLoggable(Level.INFO));

        LogLevelConfiguration.apply(Map.of("NEXUS_LOG_LEVEL", "INFO"));

        assertTrue(sdk.isLoggable(Level.INFO));
        assertFalse(sdk.isLoggable(Level.FINE));
    }
}
