package com.nexus.search.semantic.ollama;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OllamaEndpointResolverTest {

    @Test
    void nativeRuntimeNeverRewritesLoopback() {
        URI uri = URI.create("http://127.0.0.1:11434");
        assertEquals(uri, OllamaEndpointResolver.resolveForRuntime(uri, false));
    }

    @Test
    void dockerRuntimeRewritesIpv4LoopbackToHostGateway() {
        URI resolved = OllamaEndpointResolver.resolveForRuntime(
                URI.create("http://127.0.0.1:11434"), true);
        assertEquals(URI.create("http://host.docker.internal:11434"), resolved);
    }

    @Test
    void dockerRuntimeRewritesLocalhostToHostGateway() {
        URI resolved = OllamaEndpointResolver.resolveForRuntime(
                URI.create("http://localhost:11434"), true);
        assertEquals(URI.create("http://host.docker.internal:11434"), resolved);
    }

    @Test
    void dockerRuntimeRewritesLoopbackButPreservesPathAndPort() {
        URI resolved = OllamaEndpointResolver.resolveForRuntime(
                URI.create("http://127.0.0.1:9999/api"), true);
        assertEquals(URI.create("http://host.docker.internal:9999/api"), resolved);
    }

    @Test
    void rejectsRemoteHttpByDefault() {
        URI remoteDns = URI.create("http://ollama.internal.example.com:11434");
        URI remoteIp = URI.create("http://10.1.2.3:11434");
        assertThrows(IllegalArgumentException.class, () -> OllamaEndpointResolver.resolveForRuntime(remoteDns, true));
        assertThrows(IllegalArgumentException.class, () -> OllamaEndpointResolver.resolveForRuntime(remoteIp, false));
    }

    @Test
    void preservesRemoteHttps() {
        URI dns = URI.create("https://ollama.internal.example.com:11434");
        URI ipv6 = URI.create("https://[2001:db8::1]:11434");
        assertEquals(dns, OllamaEndpointResolver.resolveForRuntime(dns, true));
        assertEquals(ipv6, OllamaEndpointResolver.resolveForRuntime(ipv6, true));
    }

    @Test
    void explicitOptInAllowsRemoteHttp() {
        URI uri = URI.create("http://my-ollama:11434");
        assertEquals(uri, OllamaEndpointResolver.resolveForRuntime(uri, true, true));
    }

    @Test
    void dockerRuntimeRewritesIpv6Loopback() {
        URI resolved = OllamaEndpointResolver.resolveForRuntime(
                URI.create("http://[::1]:11434"), true);
        assertEquals(URI.create("http://host.docker.internal:11434"), resolved);
    }

    @Test
    void rejectsCredentialsEmbeddedInEndpointUri() {
        URI credentialed = URI.create("https://user:password@ollama.example.com:11434");
        assertThrows(IllegalArgumentException.class, () -> OllamaEndpointResolver.resolveForRuntime(credentialed, false));
    }

    /** Table lue aussi par {@code scripts/release/test-ollama-endpoint-policy.ps1}, pour l'assistant Windows. */
    @Test
    void verdictsMatchThePolicyTableSharedWithTheWindowsWizard() throws IOException {
        List<String> rows;
        try (InputStream table = getClass().getResourceAsStream("/ollama/endpoint-policy-cases.tsv")) {
            rows = new String(table.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        assertEquals("url\texception\tverdict", rows.get(0));
        assertTrue(rows.size() > 1, "table sans cas");
        assertAll(rows.stream().skip(1).map(row -> {
            String[] columns = row.split("\t", -1);
            return () -> assertEquals(columns[2], verdict(columns[0], Boolean.parseBoolean(columns[1])),
                    "URL " + columns[0] + ", exception " + columns[1]);
        }));
    }

    /** Verdict du démarrage : lecture de la variable par {@link URI#create}, puis règle du runtime. */
    private static String verdict(String url, boolean allowInsecureRemote) {
        try {
            OllamaEndpointResolver.resolveForRuntime(URI.create(url), false, allowInsecureRemote);
            return "accept";
        } catch (IllegalArgumentException refused) {
            return "refuse";
        }
    }
}
