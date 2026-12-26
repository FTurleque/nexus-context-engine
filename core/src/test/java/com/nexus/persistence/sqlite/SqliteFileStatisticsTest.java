package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexStatistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteFileStatisticsTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void countingFilesByLanguageSeeksTheFilesOfTheProject() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(temporaryDirectory.resolve("home")));
        StringBuilder plan = new StringBuilder();
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "EXPLAIN QUERY PLAN " + SqliteFileQueries.FILES_BY_LANGUAGE_SQL)) {
            statement.setString(1, "project");
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    plan.append(rows.getString("detail")).append('\n');
                }
            }
        }

        assertTrue(plan.toString().contains("SEARCH indexed_files USING INDEX"), plan.toString());
        assertTrue(plan.toString().contains("(project_id=?)"), plan.toString());
    }

    @Test
    void theNumbersByLanguageAddUpToTheTotal() {
        assertEquals(6L, IndexStatistics.of(Map.of("yaml", 1L, "java", 5L), 2, 3).files());
        TreeMap<String, Long> incomplete = new TreeMap<>(Map.of("java", 5L));
        assertThrows(IllegalArgumentException.class, () -> new IndexStatistics(6, 0, 0, incomplete));
    }
}
