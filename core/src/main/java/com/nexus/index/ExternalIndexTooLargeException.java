package com.nexus.index;

import java.io.IOException;

/** Export d'un outil externe refusé parce qu'il dépasse la limite de transport de son importeur. */
public final class ExternalIndexTooLargeException extends IOException {

    private static final long serialVersionUID = 1L;

    public ExternalIndexTooLargeException(String message) {
        super(message);
    }
}
