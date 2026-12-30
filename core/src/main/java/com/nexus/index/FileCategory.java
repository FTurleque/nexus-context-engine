package com.nexus.index;

public enum FileCategory {
    SOURCE,
    TEST,
    RESOURCE,
    DOCUMENTATION,
    INSTRUCTION,
    AGENT_PROFILE,
    SKILL,
    OTHER;

    /** Une instruction, un profil d'agent ou un skill ne sort que par son propre parcours, jamais par la recherche. */
    public boolean genericSearchEligible() {
        return switch (this) {
            case SOURCE, TEST, RESOURCE, DOCUMENTATION, OTHER -> true;
            case INSTRUCTION, AGENT_PROFILE, SKILL -> false;
        };
    }
}
