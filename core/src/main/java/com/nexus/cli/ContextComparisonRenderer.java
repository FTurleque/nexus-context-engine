package com.nexus.cli;

import com.nexus.exposure.PublicOutput.ComparedItem;
import com.nexus.exposure.PublicOutput.ComparedProject;
import com.nexus.exposure.PublicOutput.ContextComparison;
import com.nexus.exposure.PublicOutput.ItemChange;

import java.io.PrintStream;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Rendu humain de {@code context-compare} : {@code +} ajouté, {@code -} retiré, {@code ~} modifié. */
final class ContextComparisonRenderer {

    /** Séparateurs de ligne, tabulation et contrôles de sens, que {@link TerminalTextSanitizer} laisse passer. */
    private static final Pattern LINE_FORGING = Pattern.compile(
            "[\\n\\t\\u061C\\u200E\\u200F\\u2028\\u2029\\u202A-\\u202E\\u2066-\\u2069]");
    /** Le document rendu ne porte que des valeurs masquées : deux valeurs différentes peuvent y être égales. */
    private static final String MASKED_DIFFERENCE = "valeurs différentes, masquées";
    private static final String METADATA_LABEL = "Métadonnée ";

    private final PrintStream out;
    private int lines;

    ContextComparisonRenderer(PrintStream out) {
        this.out = out;
    }

    void render(ContextComparison comparison) {
        line("Comparaison de contextes : " + (comparison.changed() ? "" : "aucune différence, ")
                + comparison.addedItems().size() + " ajouté(s), " + comparison.removedItems().size() + " retiré(s), "
                + comparison.changedItems().size() + " modifié(s), " + comparison.unchangedItems() + " inchangé(s)");
        int summary = lines;
        field("Requête", comparison.before().query(), comparison.after().query());
        field("Explain", comparison.before().explain(), comparison.after().explain());
        field("Budget", comparison.before().tokenBudget(), comparison.after().tokenBudget());
        field("Tokens estimés", comparison.before().estimatedTokens(), comparison.after().estimatedTokens());
        if (!comparison.notCompared().contains("unservedProjects")) {
            unservedProjects(comparison.before().unservedProjects(), comparison.after().unservedProjects());
        }
        comparison.addedProjects().forEach(project -> line("+ projet " + name(project) + " (" + project.id() + ")"));
        comparison.removedProjects().forEach(project -> line("- projet " + name(project) + " (" + project.id() + ")"));
        comparison.addedItems().forEach(item -> line("+ [" + item.rank() + "] " + target(item)));
        comparison.removedItems().forEach(item -> line("- [" + item.rank() + "] " + target(item)));
        comparison.changedItems().forEach(this::change);
        list("+ exclusion ", comparison.addedExclusions());
        list("- exclusion ", comparison.removedExclusions());
        comparison.metadata().forEach(change -> {
            if (change.added().isEmpty() && change.removed().isEmpty()) {
                transition(METADATA_LABEL + change.key(), change.before(), change.after());
            }
            list(METADATA_LABEL + change.key() + " : + ", change.added());
            list(METADATA_LABEL + change.key() + " : - ", change.removed());
        });
        if (comparison.changed() && lines == summary) {
            line("Requête ou projets non servis : " + MASKED_DIFFERENCE);
        }
        if (!comparison.notCompared().isEmpty()) {
            line("Non comparé : " + String.join(", ", comparison.notCompared()));
        }
    }

    private void change(ItemChange change) {
        ComparedItem before = change.before();
        ComparedItem after = change.after();
        line("~ [" + before.rank() + " -> " + after.rank() + "] " + target(after));
        int header = lines;
        field("    élément", target(before), target(after));
        field("    score", before.score(), after.score());
        change.scoreComponents().forEach(score -> transition("    " + score.component(), score.before(), score.after()));
        field("    tokens", before.estimatedTokens(), after.estimatedTokens());
        field("    tronqué", before.truncated(), after.truncated());
        field("    origine", before.origin(), after.origin());
        field("    confiance", before.trust(), after.trust());
        list("    + raison ", change.addedReasons());
        list("    - raison ", change.removedReasons());
        if (change.content() != null) {
            line("    contenu modifié");
        }
        if (lines == header && before.rank() == after.rank()) {
            line("    " + MASKED_DIFFERENCE);
        }
    }

    private static String target(ComparedItem item) {
        return (item.project() == null ? "" : "[" + name(item.project()) + "] ") + item.type() + " " + item.path()
                + (item.symbol() == null ? "" : "#" + item.symbol())
                + (item.startLine() == null && item.endLine() == null ? ""
                        : ":" + bound(item.startLine()) + "-" + bound(item.endLine()));
    }

    private static String bound(Integer line) {
        return line == null ? "?" : line.toString();
    }

    /** Deux projets de même nom ne se distinguent que par leur identifiant, seul comparé. */
    private void unservedProjects(List<ComparedProject> before, List<ComparedProject> after) {
        List<String> beforeIds = before.stream().map(ComparedProject::id).toList();
        List<String> afterIds = after.stream().map(ComparedProject::id).toList();
        if (Set.copyOf(beforeIds).equals(Set.copyOf(afterIds))) {
            return;
        }
        List<String> beforeNames = before.stream().map(ContextComparisonRenderer::name).toList();
        List<String> afterNames = after.stream().map(ContextComparisonRenderer::name).toList();
        boolean sameNames = beforeNames.equals(afterNames);
        transition("Projets non servis", sameNames ? beforeIds : beforeNames, sameNames ? afterIds : afterNames);
    }

    /** Nom du projet, ou son identifiant quand le document ne porte pas de nom. */
    private static String name(ComparedProject project) {
        return project.name() == null ? project.id() : project.name();
    }

    /** Champ du contrat : absent d'un côté, il n'est pas comparé, donc pas affiché comme un changement. */
    private void field(String label, Object before, Object after) {
        if (before != null && after != null && !before.equals(after)) {
            transition(label, before, after);
        }
    }

    /** Différence établie par la comparaison : deux valeurs rendues égales ont donc été masquées. */
    private void transition(String label, Object before, Object after) {
        line(label + " : " + (Objects.equals(before, after) ? MASKED_DIFFERENCE
                : shown(before) + " -> " + shown(after)));
    }

    private static Object shown(Object value) {
        return value == null ? "absent" : value;
    }

    private void list(String prefix, List<String> values) {
        values.forEach(value -> line(prefix + value));
    }

    /** Une valeur ne forge ni ligne, ni colonne, ni ordre d'affichage : ces caractères sortent échappés. */
    private void line(String text) {
        lines++;
        out.println(TerminalTextSanitizer.sanitize(LINE_FORGING.matcher(text).replaceAll(
                match -> String.format(Locale.ROOT, "\\\\u%04X", (int) match.group().charAt(0)))));
    }
}
