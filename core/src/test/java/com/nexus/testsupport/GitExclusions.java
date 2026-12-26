package com.nexus.testsupport;

import com.nexus.context.source.git.GitPathExclusions;
import com.nexus.scan.rules.ProjectIgnoreMatcher;

/** Exclusions du scan appliquées au contexte Git, comme dans la composition de production. */
public final class GitExclusions {

    public static final GitPathExclusions PROJECT_RULES =
            (root, budget) -> new ProjectIgnoreMatcher(root, budget::bytes)::isFileIgnored;

    private GitExclusions() {
    }
}
