package com.nexus.architecture;

import com.nexus.context.DefaultContextBuilder;
import com.nexus.context.FederatedContextService;
import com.nexus.index.jdt.JdtLanguageServerCodeIntelligenceProvider;
import com.nexus.index.minos.MinosCodeIndexImporter;
import com.nexus.index.scan.ProjectScanner;
import com.nexus.search.FederatedSearchService;
import com.nexus.search.SearchService;
import com.nexus.search.semantic.SemanticIndexingService;
import com.nexus.search.semantic.SemanticSearchStrategy;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Un service du cœur a un seul constructeur public, celui de la composition : une valeur par défaut choisie
 * par un constructeur plus court contournerait les bornes résolues au démarrage.
 */
class CoreConstructorSurfaceTest {

    @ParameterizedTest
    @ValueSource(classes = {
            DefaultContextBuilder.class,
            FederatedContextService.class,
            FederatedSearchService.class,
            JdtLanguageServerCodeIntelligenceProvider.class,
            MinosCodeIndexImporter.class,
            ProjectScanner.class,
            SearchService.class,
            SemanticIndexingService.class,
            SemanticSearchStrategy.class})
    void aCoreServiceHasASinglePublicConstructor(Class<?> service) {
        assertEquals(1, service.getConstructors().length, service.getName());
    }
}
