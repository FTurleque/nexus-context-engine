package com.nexus.exposure;

import com.nexus.exposure.PublicOutput.ComparedContext;
import com.nexus.exposure.PublicOutput.ComparedItem;
import com.nexus.exposure.PublicOutput.ComparedProject;
import com.nexus.exposure.PublicOutput.ContextComparison;
import com.nexus.exposure.PublicOutput.ItemChange;
import com.nexus.exposure.PublicOutput.MetadataChange;
import com.nexus.exposure.PublicOutput.ScoreComponentChange;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.redaction.OversizedSecretException;

import java.util.Comparator;
import java.util.List;

import static com.nexus.security.redaction.SensitiveContentRedactor.redactField;

/**
 * Masquage d'une comparaison brute : chaque texte lu dans un document passe par la redaction des secrets et par
 * le filtre public des chemins internes, comme dans une sortie de contexte ; la requête du client et les chemins,
 * déjà validés comme relatifs, ne passent que par la redaction. Un texte refusé par elle sort en
 * {@code [REDACTED]}. Les listes triées par nom le sont sur le nom rendu.
 */
final class ContextComparisonProjection {

    private static final PublicDiagnosticPolicy DIAGNOSTICS = PublicDiagnosticPolicy.internal();

    private ContextComparisonProjection() {
    }

    static ContextComparison project(ContextComparison raw) {
        return new ContextComparison(raw.kind(), raw.changed(), context(raw.before()), context(raw.after()),
                projects(raw.addedProjects()), projects(raw.removedProjects()), raw.unchangedItems(),
                raw.addedItems().stream().map(ContextComparisonProjection::item).toList(),
                raw.removedItems().stream().map(ContextComparisonProjection::item).toList(),
                raw.changedItems().stream().map(ContextComparisonProjection::change).toList(),
                texts(raw.addedExclusions()), texts(raw.removedExclusions()),
                raw.metadata().stream()
                        .map(change -> new MetadataChange(metadataKey(change.key()), text(change.before()),
                                text(change.after()), texts(change.added()), texts(change.removed())))
                        .sorted(Comparator.comparing(MetadataChange::key)).toList(),
                raw.notCompared());
    }

    private static ComparedContext context(ComparedContext context) {
        return new ComparedContext(redactField(context.query()), context.explain(), context.tokenBudget(),
                context.estimatedTokens(), context.items(), context.unknownFields(),
                projects(context.unservedProjects()));
    }

    private static List<ComparedProject> projects(List<ComparedProject> projects) {
        return projects.stream().map(ContextComparisonProjection::project).toList();
    }

    private static ComparedProject project(ComparedProject project) {
        return project == null ? null : new ComparedProject(text(project.id()), text(project.name()));
    }

    private static ComparedItem item(ComparedItem item) {
        return new ComparedItem(project(item.project()), item.rank(), text(item.type()),
                redactField(item.path()), text(item.symbol()), item.startLine(), item.endLine(), item.score(),
                item.estimatedTokens(), item.truncated(), text(item.origin()), text(item.trust()));
    }

    private static ItemChange change(ItemChange change) {
        return new ItemChange(item(change.before()), item(change.after()), change.scoreDelta(),
                change.scoreComponents().stream()
                        .map(score -> new ScoreComponentChange(text(score.component()), score.before(),
                                score.after(), score.delta()))
                        .sorted(Comparator.comparing(ScoreComponentChange::component)).toList(),
                texts(change.addedReasons()), texts(change.removedReasons()), change.content());
    }

    /** La suite du premier point peut venir du document : seule, un chemin interne y est reconnu. */
    private static String metadataKey(String key) {
        int dot = key.indexOf('.') + 1;
        return key.substring(0, dot) + text(key.substring(dot));
    }

    private static List<String> texts(List<String> values) {
        return values.stream().map(ContextComparisonProjection::text).toList();
    }

    private static String text(String value) {
        try {
            return DIAGNOSTICS.text(value);
        } catch (OversizedSecretException refused) {
            return "[REDACTED]";
        }
    }
}
