package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;

/** Conversation LSP avec JDT LS, de l'initialisation à la fermeture. */
interface JdtSession extends AutoCloseable {

    void initialize() throws IOException;

    JsonNode request(String method, JsonNode params) throws IOException;

    void notify(String method, JsonNode params) throws IOException;

    @Override
    void close();
}
