package com.nexus.index;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileCategoryTest {

    @Test
    void onlyInstructionsAgentProfilesAndSkillsAreExcludedFromTheGenericSearch() {
        assertEquals(
                List.of(FileCategory.SOURCE, FileCategory.TEST, FileCategory.RESOURCE,
                        FileCategory.DOCUMENTATION, FileCategory.OTHER),
                Arrays.stream(FileCategory.values()).filter(FileCategory::genericSearchEligible).toList());
    }
}
