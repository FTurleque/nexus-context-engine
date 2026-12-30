package com.nexus.search;

import com.nexus.project.FederationDeadlinePolicy;

/** Fabrique de test de {@link FederatedSearchService} : échéance par défaut. */
public final class FederatedSearchServices {

    private FederatedSearchServices() {
    }

    public static FederatedSearchService of(SearchService searchService) {
        return new FederatedSearchService(searchService, FederationDeadlinePolicy.defaults());
    }
}
