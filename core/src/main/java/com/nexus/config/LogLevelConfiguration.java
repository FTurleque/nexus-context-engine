package com.nexus.config;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Règle le niveau des journaux de la CLI et du serveur MCP d'après {@code NEXUS_LOG_LEVEL}.
 *
 * <p>Les valeurs sont les noms de {@link System.Logger.Level}, sans tenir compte de la casse :
 * {@code ALL}, {@code TRACE}, {@code DEBUG}, {@code INFO}, {@code WARNING}, {@code ERROR}, {@code OFF}.
 * Elles suivent la correspondance de la plateforme vers {@code java.util.logging}. Le niveau de
 * {@code java.util.logging} s'applique au logger racine et à ses gestionnaires console, qui écrivent sur
 * stderr : stdout reste réservé aux données de la CLI et au framing JSON-RPC du serveur MCP. Sans
 * variable (ou vide), rien ne change. Une valeur inconnue ne fait jamais échouer le démarrage : elle
 * laisse le niveau par défaut et rend un avertissement que l'appelant écrit sur stderr.</p>
 *
 * <p>Appelée une fois, en première instruction des points d'entrée {@code main} de la CLI et du serveur
 * MCP. Le module REST garde le réglage de Quarkus ({@code quarkus.log.level}).</p>
 */
public final class LogLevelConfiguration {

    public static final String ENVIRONMENT_VARIABLE = "NEXUS_LOG_LEVEL";

    private static final String ACCEPTED_VALUES = "ALL, TRACE, DEBUG, INFO, WARNING, ERROR, OFF";
    private static final int MAX_REPORTED_LENGTH = 40;

    private LogLevelConfiguration() {
    }

    /**
     * Applique le niveau demandé par {@code environment}.
     *
     * @return l'avertissement à écrire sur stderr si la valeur est inconnue, vide sinon
     */
    public static Optional<String> apply(Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        String value = environment.get(ENVIRONMENT_VARIABLE);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Optional<System.Logger.Level> requested = parse(value.strip());
        if (requested.isEmpty()) {
            return Optional.of(ENVIRONMENT_VARIABLE + "=" + printable(value)
                    + " n'est pas un niveau de journalisation reconnu ; valeurs acceptées : "
                    + ACCEPTED_VALUES + ". Le niveau par défaut est conservé.");
        }
        Level level = javaUtilLoggingLevel(requested.get());
        Logger root = Logger.getLogger("");
        root.setLevel(level);
        for (Handler handler : root.getHandlers()) {
            if (handler instanceof ConsoleHandler) {
                handler.setLevel(level);
            }
        }
        return Optional.empty();
    }

    private static Optional<System.Logger.Level> parse(String value) {
        String normalized = value.toUpperCase(Locale.ROOT);
        for (System.Logger.Level level : System.Logger.Level.values()) {
            if (level.name().equals(normalized)) {
                return Optional.of(level);
            }
        }
        return Optional.empty();
    }

    /** Correspondance de la plateforme : {@code TRACE} vaut {@code FINER}, {@code DEBUG} vaut {@code FINE}. */
    private static Level javaUtilLoggingLevel(System.Logger.Level level) {
        return switch (level) {
            case ALL -> Level.ALL;
            case TRACE -> Level.FINER;
            case DEBUG -> Level.FINE;
            case INFO -> Level.INFO;
            case WARNING -> Level.WARNING;
            case ERROR -> Level.SEVERE;
            case OFF -> Level.OFF;
        };
    }

    /** Valeur bornée et sans caractère de contrôle, avant d'être écrite sur stderr. */
    private static String printable(String value) {
        StringBuilder printable = new StringBuilder();
        value.strip().codePoints().limit(MAX_REPORTED_LENGTH).forEach(codePoint ->
                printable.appendCodePoint(Character.isISOControl(codePoint) ? '?' : codePoint));
        return "\"" + printable + "\"";
    }
}
