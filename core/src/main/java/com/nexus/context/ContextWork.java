package com.nexus.context;

import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimits;

import java.util.Objects;

/** Bornes de la découverte native et de la matérialisation, avec le travail réalisé sous chacune. */
public record ContextWork(
        ContextDiscoveryLimits discoveryLimits,
        ContextDiscoveryBudget.Snapshot discoveryWork,
        ContextMaterializationLimits materializationLimits,
        ContextMaterializationBudget.Snapshot materializationWork) {

    public ContextWork {
        Objects.requireNonNull(discoveryLimits, "discoveryLimits");
        Objects.requireNonNull(discoveryWork, "discoveryWork");
        Objects.requireNonNull(materializationLimits, "materializationLimits");
        Objects.requireNonNull(materializationWork, "materializationWork");
    }

    /** Relevé des deux budgets au moment de l'appel. */
    static ContextWork of(ContextDiscoveryBudget discovery, ContextMaterializationBudget materialization) {
        return new ContextWork(
                discovery.limits(), discovery.snapshot(), materialization.limits(), materialization.snapshot());
    }
}
