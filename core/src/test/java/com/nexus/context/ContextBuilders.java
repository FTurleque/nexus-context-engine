package com.nexus.context;

import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.context.source.ContextSourceProvider;
import com.nexus.context.source.git.GitContextSourceProvider;
import com.nexus.context.source.skill.SkillSourceProvider;
import com.nexus.project.ProjectRepository;
import com.nexus.search.SearchService;
import com.nexus.token.TokenEstimator;

import java.util.List;

/** Fabrique de test de {@link DefaultContextBuilder} : sources absentes et bornes par défaut. */
public final class ContextBuilders {

    private ContextBuilders() {
    }

    public static DefaultContextBuilder of(
            ProjectRepository projectRepository,
            SearchService searchService,
            ContextFragmentFactory fragmentFactory,
            FragmentMerger fragmentMerger,
            BudgetedContextSelector contextSelector,
            TokenEstimator tokenEstimator) {
        return of(projectRepository, searchService, fragmentFactory, fragmentMerger, contextSelector, tokenEstimator,
                List.of());
    }

    public static DefaultContextBuilder of(
            ProjectRepository projectRepository,
            SearchService searchService,
            ContextFragmentFactory fragmentFactory,
            FragmentMerger fragmentMerger,
            BudgetedContextSelector contextSelector,
            TokenEstimator tokenEstimator,
            List<ContextSourceProvider> sourceProviders) {
        return of(projectRepository, searchService, fragmentFactory, fragmentMerger, contextSelector, tokenEstimator,
                sourceProviders, List.of());
    }

    public static DefaultContextBuilder of(
            ProjectRepository projectRepository,
            SearchService searchService,
            ContextFragmentFactory fragmentFactory,
            FragmentMerger fragmentMerger,
            BudgetedContextSelector contextSelector,
            TokenEstimator tokenEstimator,
            List<ContextSourceProvider> sourceProviders,
            List<SkillSourceProvider> skillProviders) {
        return of(projectRepository, searchService, fragmentFactory, fragmentMerger, contextSelector, tokenEstimator,
                sourceProviders, skillProviders, null);
    }

    public static DefaultContextBuilder of(
            ProjectRepository projectRepository,
            SearchService searchService,
            ContextFragmentFactory fragmentFactory,
            FragmentMerger fragmentMerger,
            BudgetedContextSelector contextSelector,
            TokenEstimator tokenEstimator,
            List<ContextSourceProvider> sourceProviders,
            List<SkillSourceProvider> skillProviders,
            GitContextSourceProvider gitContextProvider) {
        return new DefaultContextBuilder(projectRepository, searchService, fragmentFactory, fragmentMerger,
                contextSelector, tokenEstimator, sourceProviders, skillProviders, gitContextProvider,
                ContextMaterializationLimits.defaults(), ContextDiscoveryLimits.defaults());
    }
}
