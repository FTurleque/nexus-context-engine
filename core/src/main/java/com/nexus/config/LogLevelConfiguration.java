package com.nexus.config;

import java.util.List;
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
 * variable (ou vide), le niveau racine ne change pas ; en revanche les journaux des dépendances qui
 * passent par SLF4J (SDK MCP, JGit), que le fournisseur {@code slf4j-jdk14} rend visibles, restent
 * limités à {@code WARNING} : leurs lignes {@code INFO} de fonctionnement nominal ne doivent pas
 * encombrer stderr ni les clients qui le capturent. Une valeur explicite et valide lève cette
 * limite et s'applique à tout. Une valeur inconnue ne fait jamais échouer le démarrage : elle laisse
 * le niveau par défaut, garde la limite et rend un avertissement que l'appelant écrit dans le journal.</p>
 *
 * <p>Appelée une fois, en première instruction des points d'entrée {@code main} de la CLI et du serveur
 * MCP. Le module REST garde le réglage de Quarkus ({@code quarkus.log.level}).</p>
 */
public final class LogLevelConfiguration {

    public static final String ENVIRONMENT_VARIABLE = "NEXUS_LOG_LEVEL";

    private static final String ACCEPTED_VALUES = "ALL, TRACE, DEBUG, INFO, WARNING, ERROR, OFF";
    private static final int MAX_REPORTED_LENGTH = 40;

    /** Préfixes des dépendances dont les messages SLF4J, visibles par {@code slf4j-jdk14}, restent à WARNING par défaut. */
    private static final List<String> QUIET_BY_DEFAULT = List.of("io.modelcontextprotocol", "org.eclipse.jgit");

    /** Références fortes : {@code java.util.logging} ne retient ses loggers que faiblement et oublierait le niveau. */
    private static final List<Logger> QUIET_LOGGERS = QUIET_BY_DEFAULT.stream().map(Logger::getLogger).toList();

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
            limitDependencyLogs(Level.WARNING);
            return Optional.empty();
        }
        Optional<System.Logger.Level> requested = parse(value.strip());
        if (requested.isEmpty()) {
            limitDependencyLogs(Level.WARNING);
            return Optional.of(ENVIRONMENT_VARIABLE + "=" + printable(value)
                    + " n'est pas un niveau de journalisation reconnu ; valeurs acceptées : "
                    + ACCEPTED_VALUES + ". Le niveau par défaut est conservé.");
        }
        Level level = javaUtilLoggingLevel(requested.get());
        limitDependencyLogs(null);
        Logger root = Logger.getLogger("");
        root.setLevel(level);
        for (Handler handler : root.getHandlers()) {
            if (handler instanceof ConsoleHandler) {
                handler.setLevel(level);
            }
        }
        return Optional.empty();
    }

    /** Fixe le niveau des journaux de dépendances SLF4J ; {@code null} les laisse hériter du niveau racine. */
    private static void limitDependencyLogs(Level level) {
        for (Logger logger : QUIET_LOGGERS) {
            logger.setLevel(level);
        }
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
