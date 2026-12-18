package com.nexus.search.semantic;

/**
 * Délai dépassé lors d'un appel au provider d'embeddings. C'est une indisponibilité pour la recherche, qui
 * dégrade, mais l'indexation ne la reprend pas : un nouvel appel attendrait de nouveau le délai entier.
 */
public final class EmbeddingProviderTimeoutException extends EmbeddingProviderUnavailableException {

    public EmbeddingProviderTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
