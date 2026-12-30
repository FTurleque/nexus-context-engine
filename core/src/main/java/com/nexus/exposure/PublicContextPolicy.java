package com.nexus.exposure;

import com.nexus.paths.RepositoryPath;

import com.nexus.context.ContextBundle;
import com.nexus.context.model.ContextItem;
import com.nexus.context.FederatedContextBundle;
import com.nexus.context.FederatedContextItem;
import com.nexus.project.ProjectDescriptor;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.PublicProjectPathPolicy;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import java.util.List;

/**
 * Politique de sortie des contextes, appliquée par {@link PublicOutputProjection} sur les trois
 * canaux, même aux bundles de producteurs tiers.
 */
public final class PublicContextPolicy {
    private PublicContextPolicy() { }

    public static ContextBundle expose(ProjectDescriptor project, ContextBundle bundle, String clientQuery) {
        var diagnostics = new PublicDiagnosticPolicy(List.of(project.rootPath()));
        return new ContextBundle(bundle.items().stream().map(item -> item(project, item)).toList(),
                bundle.tokenBudget(), bundle.estimatedTokens(), diagnostics.texts(bundle.excluded()),
                bundle.metadata().filtered(diagnostics, clientQuery));
    }

    public static FederatedContextBundle expose(List<ProjectDescriptor> projects, FederatedContextBundle bundle) {
        var diagnostics = new PublicDiagnosticPolicy(projects.stream().map(ProjectDescriptor::rootPath).toList());
        return new FederatedContextBundle(bundle.items().stream()
                .map(value -> new FederatedContextItem(value.project(), item(value.project(), value.item()))).toList(),
                bundle.tokenBudget(), bundle.estimatedTokens(), diagnostics.texts(bundle.excluded()),
                bundle.metadata().filtered(diagnostics), bundle.unservedProjects());
    }

    private static ContextItem item(ProjectDescriptor project, ContextItem item) {
        var diagnostics = new PublicDiagnosticPolicy(List.of(project.rootPath()));
        return new ContextItem(item.type(), new RepositoryPath(PublicProjectPathPolicy.expose(project.rootPath(), item.path()))
                .toPath(project.rootPath().getFileSystem()),
                symbol(diagnostics, item.symbol()), item.startLine(), item.endLine(),
                SensitiveContentRedactor.redactField(item.content()), item.score(), item.scoreComponents(),
                diagnostics.texts(item.reasons()), item.estimatedTokens(), item.truncated());
    }

    /** Le symbole d'un fragment vient d'une signature externe : refusé par la redaction, il sort masqué. */
    private static String symbol(PublicDiagnosticPolicy diagnostics, String symbol) {
        try {
            return diagnostics.text(symbol);
        } catch (OversizedSecretException exception) {
            return "[REDACTED]";
        }
    }
}
