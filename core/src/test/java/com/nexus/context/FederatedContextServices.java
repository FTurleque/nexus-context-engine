package com.nexus.context;

import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.project.FederationDeadlinePolicy;

/** Fabrique de test de {@link FederatedContextService} : échéance et bornes par défaut. */
public final class FederatedContextServices {

    private FederatedContextServices() {
    }

    public static FederatedContextService of(ContextBuilder contextBuilder) {
        return of(contextBuilder, FederationDeadlinePolicy.defaults());
    }

    public static FederatedContextService of(ContextBuilder contextBuilder, FederationDeadlinePolicy deadlinePolicy) {
        return new FederatedContextService(contextBuilder, deadlinePolicy,
                ContextMaterializationLimits.defaults(), ContextDiscoveryLimits.defaults());
    }
}
