package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.config.LogText;
import com.nexus.project.IndexStatus;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.concurrent.atomic.AtomicBoolean;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

@Readiness
@ApplicationScoped
public class NexusReadinessCheck implements HealthCheck {

    private static final System.Logger LOGGER = System.getLogger(NexusReadinessCheck.class.getName());

    private final NexusApiApplicationService service;

    /** Vrai tant que la sonde échoue : l'échec n'est journalisé qu'à son apparition (HEALTHCHECK périodique). */
    private final AtomicBoolean failing = new AtomicBoolean();

    @Inject
    public NexusReadinessCheck(NexusApiApplicationService service) {
        this.service = service;
    }

    @Override
    public HealthCheckResponse call() {
        try {
            NexusApplication.ReadinessSnapshot snapshot = service.readiness();
            if (failing.compareAndSet(true, false)) {
                LOGGER.log(System.Logger.Level.INFO, "Sonde de disponibilité NEXUS de nouveau en service");
            }
            HealthCheckResponseBuilder response = HealthCheckResponse.named("nexus-context-engine")
                    .status(snapshot.operational())
                    .withData("storage", "sqlite")
                    .withData("search", "lucene")
                    .withData("registeredProjects", snapshot.registeredProjects())
                    .withData("allProjectsReady", snapshot.allProjectsReady())
                    .withData("degraded", snapshot.degraded())
                    .withData("semanticSearchEnabled", snapshot.semanticSearchEnabled());
            for (IndexStatus status : IndexStatus.values()) {
                response.withData(
                        "projects." + status.name().toLowerCase(),
                        snapshot.projectsByStatus().getOrDefault(status, 0));
            }
            return response.build();
        } catch (RuntimeException exception) {
            if (failing.compareAndSet(false, true)) {
                LOGGER.log(System.Logger.Level.WARNING, "Sonde de disponibilité NEXUS en échec",
                        LogText.sanitized(exception));
            }
            return HealthCheckResponse.named("nexus-context-engine")
                    .down()
                    .withData("error", exception.getClass().getSimpleName())
                    .build();
        }
    }
}
