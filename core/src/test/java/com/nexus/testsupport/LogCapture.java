package com.nexus.testsupport;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Capture les enregistrements {@code java.util.logging} d'un logger (celui d'un {@code System.Logger}
 * du même nom) ; le gestionnaire et le niveau sont restaurés à la fermeture.
 */
public final class LogCapture implements AutoCloseable {

    private final Logger logger;
    private final Handler handler;
    private final Level previousLevel;
    private final List<LogRecord> records = new ArrayList<>();

    private LogCapture(String loggerName) {
        this.logger = Logger.getLogger(loggerName);
        this.previousLevel = logger.getLevel();
        this.handler = new Handler() {
            @Override
            public void publish(LogRecord entry) {
                synchronized (records) {
                    records.add(entry);
                }
            }

            @Override
            public void flush() {
                // rien à vider : les enregistrements sont conservés en mémoire
            }

            @Override
            public void close() {
                // aucune ressource à libérer : la capture se retire par LogCapture#close
            }
        };
        this.handler.setLevel(Level.ALL);
        logger.setLevel(Level.ALL);
        logger.addHandler(handler);
    }

    public static LogCapture attach(Class<?> loggingClass) {
        return new LogCapture(loggingClass.getName());
    }

    public List<LogRecord> records() {
        synchronized (records) {
            return List.copyOf(records);
        }
    }

    @Override
    public void close() {
        logger.removeHandler(handler);
        logger.setLevel(previousLevel);
    }
}
