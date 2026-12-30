package com.nexus.search.candidate;

import com.nexus.index.FileCategory;

public enum CandidateType {
    FILE,
    SYMBOL,
    TEST,
    DOCUMENTATION,
    INSTRUCTION,
    SKILL,
    GIT;

    /** Type du candidat « fichier » d'une catégorie, le même quelle que soit la stratégie qui le trouve. */
    public static CandidateType of(FileCategory category) {
        return switch (category) {
            case TEST -> TEST;
            case DOCUMENTATION -> DOCUMENTATION;
            case SOURCE, RESOURCE, INSTRUCTION, AGENT_PROFILE, SKILL, OTHER -> FILE;
        };
    }
}
