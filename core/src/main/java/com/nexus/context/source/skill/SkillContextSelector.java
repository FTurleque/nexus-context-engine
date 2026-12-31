package com.nexus.context.source.skill;

import com.nexus.paths.RepositoryPath;

import com.nexus.context.model.ContextItem;
import com.nexus.context.model.ContextSelectionResult;
import com.nexus.search.candidate.CandidateType;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import com.nexus.token.TokenEstimator;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Applique le budget dédié aux skills sans jamais tronquer leurs instructions.
 */
public final class SkillContextSelector {

    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    private final TokenEstimator tokenEstimator;

    public SkillContextSelector(TokenEstimator tokenEstimator) {
        this.tokenEstimator = Objects.requireNonNull(tokenEstimator, "tokenEstimator");
    }

    public ContextSelectionResult select(
            List<ActivatedSkill> activatedSkills,
            int budget,
            boolean explain) {
        List<String> oversized = new ArrayList<>();
        List<ActivatedSkill> redactable = new ArrayList<>();
        List<String> contents = new ArrayList<>();
        for (ActivatedSkill skill : activatedSkills) {
            try {
                contents.add(SensitiveContentRedactor.redact(skill.content().replace("\r\n", "\n")));
                redactable.add(skill);
            } catch (OversizedSecretException exception) {
                oversized.add(repositoryPath(skill.descriptor().definitionPath()) + " exclu : "
                        + OversizedSecretException.PUBLIC_REASON);
            }
        }
        activatedSkills = redactable;
        int availableTokens = 0;
        for (String content : contents) {
            availableTokens = (int) Math.min(Integer.MAX_VALUE,
                    (long) availableTokens + tokenEstimator.estimate(content));
        }
        if (activatedSkills.isEmpty()) {
            return new ContextSelectionResult(List.of(), oversized, 0, 0, 0);
        }

        List<ContextItem> items = new ArrayList<>();
        List<String> excluded = new ArrayList<>(oversized);
        int selectedTokens = 0;

        for (int index = 0; index < activatedSkills.size(); index++) {
            ActivatedSkill activated = activatedSkills.get(index);
            String content = contents.get(index);
            int estimatedTokens = tokenEstimator.estimate(content);
            int remaining = Math.max(0, budget - selectedTokens);
            if (estimatedTokens > remaining) {
                if (explain) {
                    excluded.add(repositoryPath(activated.descriptor().definitionPath())
                            + " exclu : skill complet de " + estimatedTokens
                            + " tokens estimés, " + remaining
                            + " disponibles ; les skills ne sont pas tronqués");
                }
                continue;
            }

            List<String> reasons = new ArrayList<>(activated.reasons());
            reasons.add("skill activé intégralement sous le budget dédié");
            Map<String, Double> components = new LinkedHashMap<>();
            components.put("skillMetadataScore", activated.score());

            items.add(new ContextItem(
                    CandidateType.SKILL,
                    activated.descriptor().definitionPath(),
                    null,
                    1,
                    Math.max(1, LINE_BREAK.split(content, -1).length),
                    content,
                    activated.score(),
                    components,
                    reasons,
                    estimatedTokens,
                    false));
            selectedTokens += estimatedTokens;
        }

        return new ContextSelectionResult(
                items,
                excluded,
                availableTokens,
                selectedTokens,
                0);
    }

    private static String repositoryPath(Path path) {
        return RepositoryPath.encode(path);
    }
}
