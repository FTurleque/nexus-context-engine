package com.nexus.search.candidate;

import com.nexus.index.FileCategory;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CandidateTypeTest {

    @Test
    void everyFileCategoryHasItsCandidateType() {
        Map<FileCategory, CandidateType> expected = new EnumMap<>(Map.of(
                FileCategory.SOURCE, CandidateType.FILE,
                FileCategory.TEST, CandidateType.TEST,
                FileCategory.RESOURCE, CandidateType.FILE,
                FileCategory.DOCUMENTATION, CandidateType.DOCUMENTATION,
                FileCategory.INSTRUCTION, CandidateType.FILE,
                FileCategory.AGENT_PROFILE, CandidateType.FILE,
                FileCategory.SKILL, CandidateType.FILE,
                FileCategory.OTHER, CandidateType.FILE));

        assertEquals(expected, Arrays.stream(FileCategory.values())
                .collect(Collectors.toMap(category -> category, CandidateType::of)));
    }
}
