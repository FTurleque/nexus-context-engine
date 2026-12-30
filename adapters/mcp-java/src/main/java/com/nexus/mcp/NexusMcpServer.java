package com.nexus.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.application.NexusConfiguration;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpServerSession;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Point d'entrée du serveur MCP local NEXUS utilisant le transport STDIO officiel.
 *
 * <p>Aucun message applicatif n'est écrit sur stdout : ce flux est réservé au
 * framing JSON-RPC géré par le SDK MCP.</p>
 */
public final class NexusMcpServer {

    private static final System.Logger LOGGER = System.getLogger(NexusMcpServer.class.getName());

    private NexusMcpServer() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        // Première instruction : NEXUS_LOG_LEVEL règle les journaux, qui restent sur stderr (stdout = JSON-RPC).
        // Un niveau inconnu est signalé par le journal lui-même, au niveau par défaut (WARNING), donc sur stderr.
        NexusConfiguration.applyLogLevelFromEnvironment()
                .ifPresent(warning -> LOGGER.log(System.Logger.Level.WARNING, warning));
        NexusApplication application = NexusApplication.createLongLived(NexusConfiguration.pathsFromEnvironment());
        NexusMcpTools tools = new NexusMcpTools(application, new ObjectMapper());
        List<McpServerFeatures.SyncToolSpecification> specifications = tools.specifications();
        CountDownLatch lifecycle = new CountDownLatch(1);
        AtomicBoolean resourcesClosed = new AtomicBoolean(false);

        McpFrameGate frameGate = new McpFrameGate();
        McpStdioInputStream lifecycleInput = new McpStdioInputStream(
                System.in,
                McpStdioInputStream.DEFAULT_MAX_FRAME_BYTES,
                frameGate,
                () -> {
                    frameGate.awaitAnswers();
                    lifecycle.countDown();
                });
        StdioServerTransportProvider transportProvider = new StdioServerTransportProvider(
                frameGate.sdkMapper,
                lifecycleInput,
                System.out) {
            @Override
            public void setSessionFactory(McpServerSession.Factory sessionFactory) {
                super.setSessionFactory(transport -> {
                    frameGate.answerThrough(transport);
                    return sessionFactory.create(transport);
                });
            }
        };

        McpSyncServer server = McpServer.sync(transportProvider)
                .serverInfo("nexus-context-engine", version())
                .capabilities(McpSchema.ServerCapabilities.builder()
                        .tools(false)
                        .build())
                .tools(specifications.toArray(McpServerFeatures.SyncToolSpecification[]::new))
                .build();

        Runtime.getRuntime().addShutdownHook(new Thread(
                () -> closeResourcesOnce(server, application, resourcesClosed),
                "nexus-mcp-shutdown"));
        try {
            lifecycle.await();
        } finally {
            closeResourcesOnce(server, application, resourcesClosed);
        }
        // La JVM s'arrête seule. Ce délai, sur un fil démon, vaut pour une requête que le SDK retient sans fin.
        CompletableFuture.delayedExecutor(McpFrameGate.GRACE_SECONDS, TimeUnit.SECONDS).execute(() -> System.exit(0));
    }

    private static void closeResourcesOnce(
            McpSyncServer server,
            NexusApplication application,
            AtomicBoolean resourcesClosed) {
        if (resourcesClosed.compareAndSet(false, true)) {
            closeResources(server, application);
        }
    }

    private static void closeResources(McpSyncServer server, NexusApplication application) {
        try {
            server.closeGracefully();
        } finally {
            try {
                application.close();
            } catch (IOException exception) {
                LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Impossible de fermer les readers Lucene du serveur MCP",
                        exception);
            }
        }
    }

    private static String version() {
        String implementationVersion = NexusMcpServer.class.getPackage().getImplementationVersion();
        return implementationVersion == null || implementationVersion.isBlank()
                ? "0.0.0-dev"
                : implementationVersion;
    }
}
