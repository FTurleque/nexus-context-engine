package com.nexus.context.source;

import java.util.function.LongSupplier;

/** Budgets de découverte à horloge injectée, pour les tests qui ne mesurent aucun temps réel. */
public final class DiscoveryBudgets {

    private DiscoveryBudgets() {
    }

    public static ContextDiscoveryBudget withClock(ContextDiscoveryLimits limits, LongSupplier nanoClock) {
        return new ContextDiscoveryBudget(limits, nanoClock);
    }
}
