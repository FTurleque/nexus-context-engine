package com.nexus.application;

import com.nexus.config.LogText;

import java.util.Objects;
import java.util.UUID;

/**
 * Trace serveur d'une erreur interne d'un adaptateur, avec un identifiant de corrélation.
 *
 * <p>L'identifiant est tiré au hasard à chaque erreur : il ne dérive ni de la requête, ni de
 * l'exception, ni d'un chemin. L'adaptateur le renvoie au client à côté de son code d'erreur public ;
 * l'exception (message et pile) n'est écrite que dans le journal de l'opérateur, sous forme d'une copie
 * assainie par {@link LogText} : un message qui reprend une valeur du client ne forge pas de ligne de
 * journal et ne dépasse pas {@link LogText#MAX_MESSAGE_CODE_POINTS} points de code. Les REST et
 * MCP partagent cette classe pour ne pas dupliquer le format du message ni la génération de
 * l'identifiant (capacité OpenSpec {@code operational-logging}).</p>
 */
public final class InternalFailureTrace {

    private static final System.Logger LOGGER = System.getLogger(InternalFailureTrace.class.getName());

    private InternalFailureTrace() {
    }

    /** Identifiant de corrélation d'une erreur interne journalisée. */
    public record Trace(String correlationId) {
        public Trace {
            Objects.requireNonNull(correlationId, "correlationId");
        }
    }

    /**
     * Journalise {@code failure} avec un nouvel identifiant et le rend à l'appelant.
     *
     * @param level niveau de l'enregistrement
     * @param code code d'erreur public renvoyé au client (par exemple {@code io_error})
     * @param failure exception d'origine, pile comprise
     */
    public static Trace log(System.Logger.Level level, String code, Throwable failure) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(failure, "failure");
        String correlationId = UUID.randomUUID().toString();
        LOGGER.log(level, "Erreur interne NEXUS " + code + " [" + correlationId + "]", LogText.sanitized(failure));
        return new Trace(correlationId);
    }
}
