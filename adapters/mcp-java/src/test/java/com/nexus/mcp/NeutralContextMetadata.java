package com.nexus.mcp;

import com.nexus.context.ContextMaterializationLimits;
import com.nexus.context.ContextMetadata;
import com.nexus.context.ContextWork;
import com.nexus.context.FederatedContextMetadata;
import com.nexus.context.source.ContextDiscoveryLimits;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/** Métadonnées à zéro pour un test qui construit un bundle. */
final class NeutralContextMetadata {

    private NeutralContextMetadata() {
    }

    static ContextMetadata simple() {
        return withDiagnostics(List.of());
    }

    /** Les trois listes de diagnostics d'un contexte valent {@code diagnostics}. */
    static ContextMetadata withDiagnostics(List<String> diagnostics) {
        List<String> none = List.of();
        return new ContextMetadata("", "",
                new ContextMetadata.CandidateCounts(0, 0, 0L, 0, 0, 0, 0),
                new ContextMetadata.InstructionUsage(none, 0, none, 0, 0, 0),
                new ContextMetadata.SkillUsage(none, 0, none, diagnostics, none, none, 0, 0, 0, 0, none, false),
                new ContextMetadata.GitUsage("", false, false, diagnostics, 0, 0, 0, 0, 0, 0, null),
                new ContextMetadata.SelectionTotals(0, 0, 0, 0, 0, 0.0d),
                unusedWork(), new TreeMap<>(), diagnostics);
    }

    static FederatedContextMetadata federated() {
        SortedMap<String, Integer> none = new TreeMap<>();
        return new FederatedContextMetadata(List.of(),
                new FederatedContextMetadata.ProjectBudgets(none, none, 0, none, none, none, none),
                new FederatedContextMetadata.RefillTotals(0, 0, 0), List.of(), 0, "", "", unusedWork(), null);
    }

    private static ContextWork unusedWork() {
        ContextDiscoveryLimits discovery = ContextDiscoveryLimits.defaults();
        ContextMaterializationLimits materialization = ContextMaterializationLimits.defaults();
        return new ContextWork(discovery, discovery.newBudget().snapshot(),
                materialization, materialization.newBudget().snapshot());
    }
}
