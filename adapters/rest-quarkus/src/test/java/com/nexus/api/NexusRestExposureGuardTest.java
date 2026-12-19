package com.nexus.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NexusRestExposureGuardTest {

    @Test
    void hardenedExposureRequiresPrivateStorageAndStrictTraversal() {
        for (String mode : java.util.List.of("direct-https", "reverse-proxy-https", "local")) {
            configureReverseProxyHttpsTransport("127.0.0.1");
            rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, mode);
            rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "true");
            rememberAndSet(com.nexus.config.NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY, "false");
            var error = assertThrows(IllegalStateException.class,
                    () -> { if (mode.equals("local")) validateLoopbackRestHost(); else validateWildcardRestHost(); });
            assertTrue(error.getMessage().contains("NEXUS_REQUIRE_PRIVATE_STORAGE"));
            rememberAndSet(com.nexus.config.NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY, "true");
            rememberAndSet(com.nexus.config.SecurityPolicy.STRICT_PATH_IO_PROPERTY, "false");
            error = assertThrows(IllegalStateException.class,
                    () -> { if (mode.equals("local")) validateLoopbackRestHost(); else validateWildcardRestHost(); });
            assertTrue(error.getMessage().contains("NEXUS_REQUIRE_STRICT_PATH_IO"));
            rememberAndSet(com.nexus.config.SecurityPolicy.STRICT_PATH_IO_PROPERTY, "true");
        }
    }

    private static final String STRONG_TOKEN =
            "6df1462d571a6925e3bc3934ee10c6c55a965116fb47e2bc4db77ac7a5d69d34";

    private final Map<String, String> previousProperties = new LinkedHashMap<>();

    @TempDir
    Path temporaryDirectory;

    @BeforeEach
    void configureRemotePrerequisites() throws Exception {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "false");
        rememberAndSet(com.nexus.config.NexusPaths.REQUIRE_PRIVATE_STORAGE_PROPERTY, "true");
        rememberAndSet(com.nexus.config.SecurityPolicy.STRICT_PATH_IO_PROPERTY, "true");
        rememberAndSet(NexusRestSecurity.LOCAL_TRUST_PROPERTY, "false");
        rememberAndSet(NexusRestSecurity.TOKEN_PROPERTY, STRONG_TOKEN);
        rememberAndSet(
                NexusRestProjectRootPolicy.ROOTS_PROPERTY,
                Files.createDirectories(temporaryDirectory.resolve("workspace")).toString());
    }

    @AfterEach
    void restoreProperties() {
        com.nexus.config.SecurityPolicy.resetForTests();
        previousProperties.forEach((name, value) -> {
            if (value == null) {
                System.clearProperty(name);
            } else {
                System.setProperty(name, value);
            }
        });
    }

    @Test
    void theRestGuardThenTheCompositionRootInstallTheSameProcessPosture() {
        com.nexus.config.SecurityPolicy.resetForTests();
        // Garde REST : tout l'environnement du processus ; composition root : les deux variables de posture.
        com.nexus.config.SecurityPolicy.configure(System.getenv());
        Map<String, String> filtered = new LinkedHashMap<>();
        for (String name : java.util.List.of(
                com.nexus.config.SecurityPolicy.STRICT_PATH_IO_ENV,
                com.nexus.config.NexusPaths.REQUIRE_PRIVATE_STORAGE_ENVIRONMENT_VARIABLE)) {
            if (System.getenv(name) != null) {
                filtered.put(name, System.getenv(name));
            }
        }

        assertDoesNotThrow(() -> com.nexus.config.SecurityPolicy.configure(filtered));
    }

    @Test
    void aPostureDifferentFromTheOneInstalledByTheRestGuardIsRefused() {
        com.nexus.config.SecurityPolicy.resetForTests();
        com.nexus.config.SecurityPolicy.configure(Map.of(com.nexus.config.SecurityPolicy.STRICT_PATH_IO_ENV, "true"));

        Map<String, String> other = Map.of(com.nexus.config.SecurityPolicy.STRICT_PATH_IO_ENV, "false");
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> com.nexus.config.SecurityPolicy.configure(other));

        assertTrue(refused.getMessage().contains("NEXUS_REQUIRE_STRICT_PATH_IO"));
    }

    @Test
    void loopbackRequiresAuthenticationByDefault() {
        rememberAndClear(NexusRestSecurity.TOKEN_PROPERTY);
        rememberAndClear(NexusRestProjectRootPolicy.ROOTS_PROPERTY);

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);

        assertTrue(error.getMessage().contains(NexusRestSecurity.TOKEN_ENVIRONMENT_VARIABLE));
        assertTrue(error.getMessage().contains(NexusRestSecurity.LOCAL_TRUST_ENVIRONMENT_VARIABLE));
    }

    @Test
    void explicitLocalTrustPreservesUnauthenticatedLoopbackMode() {
        rememberAndSet(NexusRestSecurity.LOCAL_TRUST_PROPERTY, "true");
        rememberAndClear(NexusRestSecurity.TOKEN_PROPERTY);
        rememberAndClear(NexusRestProjectRootPolicy.ROOTS_PROPERTY);

        assertDoesNotThrow(this::validateLoopbackRestHost);
    }

    @Test
    void hardenedLoopbackAcceptsStrongTokenAndProjectRootAllowlist() {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "true");
        assertDoesNotThrow(this::validateLoopbackRestHost);
    }

    @Test
    void hardenedLoopbackTakesPrecedenceOverExplicitLocalTrust() {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "true");
        rememberAndSet(NexusRestSecurity.LOCAL_TRUST_PROPERTY, "true");
        rememberAndClear(NexusRestSecurity.TOKEN_PROPERTY);

        assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
    }

    @Test
    void hardenedLoopbackRejectsMissingOrWeakToken() {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "true");
        rememberAndClear(NexusRestSecurity.TOKEN_PROPERTY);
        IllegalStateException missing = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
        assertTrue(missing.getMessage().contains(NexusRestSecurity.TOKEN_ENVIRONMENT_VARIABLE));

        rememberAndSet(NexusRestSecurity.TOKEN_PROPERTY, "weak-token");
        IllegalStateException weak = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
        assertTrue(weak.getMessage().contains(NexusRestSecurity.TOKEN_ENVIRONMENT_VARIABLE));
    }

    @Test
    void hardenedLoopbackRejectsMissingProjectRootAllowlist() {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "true");
        rememberAndClear(NexusRestProjectRootPolicy.ROOTS_PROPERTY);
        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
        assertTrue(error.getMessage().contains(NexusRestProjectRootPolicy.ROOTS_ENVIRONMENT_VARIABLE));
    }

    @Test
    void hardenedLoopbackRejectsInvalidBooleanConfiguration() {
        rememberAndSet(NexusRestSecurity.LOCAL_HARDENING_PROPERTY, "sometimes");
        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
        assertTrue(error.getMessage().contains(NexusRestSecurity.LOCAL_HARDENING_ENVIRONMENT_VARIABLE));
    }

    @Test
    void localTrustRejectsInvalidBooleanConfiguration() {
        rememberAndSet(NexusRestSecurity.LOCAL_TRUST_PROPERTY, "sometimes");
        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateLoopbackRestHost);
        assertTrue(error.getMessage().contains(NexusRestSecurity.LOCAL_TRUST_ENVIRONMENT_VARIABLE));
    }

    @Test
    void acceptsDockerLoopbackForwardDeclaredAsIpv4Loopback() {
        configureDockerLoopbackForward("127.0.0.1");
        assertDoesNotThrow(this::validateWildcardRestHost);
    }

    @Test
    void acceptsDockerLoopbackForwardDeclaredAsLocalhost() {
        configureDockerLoopbackForward("localhost");
        assertDoesNotThrow(this::validateWildcardRestHost);
    }

    @Test
    void rejectsDockerLoopbackForwardDeclaredAsWildcard() {
        configureDockerLoopbackForward("0.0.0.0");
        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_ENVIRONMENT_VARIABLE));
    }

    @Test
    void rejectsDockerLoopbackForwardWithoutReliableDeclaration() {
        rememberAndSet(NexusRestSecurity.RUNTIME_PROPERTY, "docker");
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "loopback-forward");
        rememberAndClear(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_PROPERTY);

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_ENVIRONMENT_VARIABLE));
    }

    @Test
    void rejectsLoopbackForwardOutsideDocker() {
        rememberAndSet(NexusRestSecurity.RUNTIME_PROPERTY, "native");
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "loopback-forward");
        rememberAndSet(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_PROPERTY, "127.0.0.1");

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains("NEXUS_RUNTIME=docker"));
    }

    @Test
    void acceptsDirectHttpsOnlyWithTlsMaterialAndHttpDisabled() {
        configureDirectHttpsTransport();
        assertDoesNotThrow(this::validateWildcardRestHost);
    }

    @Test
    void rejectsDirectHttpsWithoutEffectiveTlsMaterial() {
        rememberAndSet(NexusRestSecurity.RUNTIME_PROPERTY, "native");
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "direct-https");
        rememberAndSet(NexusRestTransportPolicy.INSECURE_REQUESTS_PROPERTY, "disabled");
        rememberAndClear(NexusRestTransportPolicy.LEGACY_KEYSTORE_FILE_PROPERTY);
        rememberAndClear(NexusRestTransportPolicy.LEGACY_CERTIFICATE_FILES_PROPERTY);
        rememberAndClear(NexusRestTransportPolicy.LEGACY_KEY_FILES_PROPERTY);

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains("configuration TLS serveur Quarkus"));
    }

    @Test
    void rejectsDirectHttpsWhilePlainHttpListenerRemainsEnabled() {
        configureDirectHttpsTransport();
        rememberAndSet(NexusRestTransportPolicy.INSECURE_REQUESTS_PROPERTY, "enabled");

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains(NexusRestTransportPolicy.INSECURE_REQUESTS_PROPERTY));
    }

    @Test
    void acceptsExplicitRemoteReverseProxyHttpsWithTlsAndTrustedProxyBoundary() {
        configureReverseProxyHttpsTransport("127.0.0.1");
        assertDoesNotThrow(this::validateWildcardRestHost);
    }

    @Test
    void rejectsReverseProxyHttpsWithoutProxyAddressForwarding() {
        configureReverseProxyHttpsTransport("127.0.0.1");
        rememberAndSet(NexusRestTransportPolicy.PROXY_ADDRESS_FORWARDING_PROPERTY, "false");

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains(NexusRestTransportPolicy.PROXY_ADDRESS_FORWARDING_PROPERTY));
    }

    @Test
    void rejectsReverseProxyHttpsWithoutExplicitTrustedProxy() {
        configureReverseProxyHttpsTransport("127.0.0.1");
        rememberAndClear(NexusRestTransportPolicy.TRUSTED_PROXIES_PROPERTY);

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains(NexusRestTransportPolicy.TRUSTED_PROXIES_PROPERTY));
    }

    @Test
    void rejectsReverseProxyHttpsWithCatchAllTrustedProxy() {
        configureReverseProxyHttpsTransport("0.0.0.0/0");

        IllegalStateException error = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(error.getMessage().contains("plage de confiance globale"));
    }

    @Test
    void remoteExposureStillRejectsMissingOrWeakBearerToken() {
        configureReverseProxyHttpsTransport("127.0.0.1");
        rememberAndClear(NexusRestSecurity.TOKEN_PROPERTY);
        assertThrows(IllegalStateException.class, this::validateWildcardRestHost);

        rememberAndSet(NexusRestSecurity.TOKEN_PROPERTY, "weak-token");
        IllegalStateException weak = assertThrows(IllegalStateException.class, this::validateWildcardRestHost);
        assertTrue(weak.getMessage().contains(NexusRestSecurity.TOKEN_ENVIRONMENT_VARIABLE));
    }

    private void configureDockerLoopbackForward(String declaredForward) {
        rememberAndSet(NexusRestSecurity.RUNTIME_PROPERTY, "docker");
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "loopback-forward");
        rememberAndSet(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_PROPERTY, declaredForward);
    }

    private void configureDirectHttpsTransport() {
        rememberAndSet(NexusRestSecurity.RUNTIME_PROPERTY, "native");
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "direct-https");
        rememberAndSet(NexusRestTransportPolicy.INSECURE_REQUESTS_PROPERTY, "disabled");
        rememberAndSet(
                NexusRestTransportPolicy.LEGACY_KEYSTORE_FILE_PROPERTY,
                temporaryDirectory.resolve("server-keystore.p12").toString());
        rememberAndClear(NexusRestSecurity.DOCKER_HOST_FORWARD_ADDRESS_PROPERTY);
    }

    private void configureReverseProxyHttpsTransport(String trustedProxy) {
        configureDirectHttpsTransport();
        rememberAndSet(NexusRestSecurity.EXPOSURE_MODE_PROPERTY, "reverse-proxy-https");
        rememberAndSet(NexusRestTransportPolicy.PROXY_ADDRESS_FORWARDING_PROPERTY, "true");
        rememberAndSet(NexusRestTransportPolicy.TRUSTED_PROXIES_PROPERTY, trustedProxy);
    }

    @Test
    void loopbackListenerMustUseALiteralLoopbackHost() {
        rememberAndSet(NexusRestSecurity.LOCAL_TRUST_PROPERTY, "true");
        for (String host : java.util.List.of("127.0.0.1", "localhost", "LocalHost", "::1")) {
            assertDoesNotThrow(() -> validateRestHost(host), host);
        }
        for (String host : java.util.List.of("127.0.0.2", "0:0:0:0:0:0:0:1")) {
            IllegalStateException error = assertThrows(IllegalStateException.class, () -> validateRestHost(host), host);
            assertTrue(error.getMessage().contains("quarkus.http.host=127.0.0.1, localhost ou ::1"), error.getMessage());
        }
    }

    private void validateLoopbackRestHost() {
        validateRestHost("127.0.0.1");
    }

    private static void validateRestHost(String host) {
        NexusRestExposureGuard guard = new NexusRestExposureGuard();
        guard.host = host;
        guard.validateExposure();
    }

    // Non-régression de l'assistant de restauration : une propriété absente à l'origine doit être de
    // nouveau absente après plusieurs poses, sinon la valeur posée fuit vers les classes suivantes et la
    // suite ne dépend plus que de l'ordre (voir openspec/changes/rest-suite-independante-de-l-ordre).
    @Test
    void anAbsentPropertySetSeveralTimesIsAbsentAgainOnceRestored() {
        String name = "nexus.test.remember-probe-absent";
        System.clearProperty(name);
        try {
            rememberAndSet(name, "first");
            rememberAndSet(name, "second");
            rememberAndClear(name);
            rememberAndSet(name, "third");
            assertEquals("third", System.getProperty(name));

            restoreProperties();

            assertNull(System.getProperty(name));
        } finally {
            System.clearProperty(name);
        }
    }

    @Test
    void aPresentPropertySetSeveralTimesGetsItsOriginalValueBackOnceRestored() {
        String name = "nexus.test.remember-probe-present";
        System.setProperty(name, "original");
        try {
            rememberAndSet(name, "first");
            rememberAndSet(name, "second");
            rememberAndClear(name);
            assertNull(System.getProperty(name));

            restoreProperties();

            assertEquals("original", System.getProperty(name));
        } finally {
            System.clearProperty(name);
        }
    }

    private void validateWildcardRestHost() {
        NexusRestExposureGuard guard = new NexusRestExposureGuard();
        guard.host = "0.0.0.0";
        guard.validateExposure();
    }

    private void rememberAndSet(String name, String value) {
        remember(name);
        System.setProperty(name, value);
    }

    private void rememberAndClear(String name) {
        remember(name);
        System.clearProperty(name);
    }

    /**
     * Retient la valeur d'origine une seule fois. {@code putIfAbsent} ne convient pas : une valeur
     * d'origine absente est stockée comme {@code null}, que {@code putIfAbsent} traite comme une clé
     * libre et écrase au deuxième appel par la valeur déjà posée par le test, qui fuit alors vers les
     * classes suivantes.
     */
    private void remember(String name) {
        if (!previousProperties.containsKey(name)) {
            previousProperties.put(name, System.getProperty(name));
        }
    }
}
