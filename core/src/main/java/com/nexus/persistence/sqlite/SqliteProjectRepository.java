package com.nexus.persistence.sqlite;

import com.nexus.persistence.PersistenceException;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRepository;
import com.nexus.project.ProjectSourceType;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public final class SqliteProjectRepository implements ProjectRepository {

    private final SqliteDatabase database;

    public SqliteProjectRepository(SqliteDatabase database) {
        this.database = database;
    }

    @Override
    public ProjectDescriptor save(ProjectDescriptor project) {
        try {
            return database.writeTransaction("save project " + project.id(), connection -> {
                int affectedRows = upsertProject(connection, project);
                if (affectedRows == 0) {
                    return findByRootPath(connection, project.rootPath())
                            .orElseThrow(() -> new SQLException(
                                    "Projet concurrent introuvable après conflit root_path : "
                                            + project.rootPath()));
                }
                replaceLanguages(connection, project.id(), project.languages());
                replaceTechnologies(connection, project.id(), project.technologies());
                return project;
            });
        } catch (SQLException exception) {
            throw new PersistenceException("Impossible d'enregistrer le projet " + project.id(), exception);
        }
    }

    @Override
    public Optional<ProjectDescriptor> findById(UUID projectId) {
        return findOne("SELECT * FROM projects WHERE id = ?", projectId.toString());
    }

    @Override
    public List<ProjectDescriptor> findByIds(List<UUID> projectIds) {
        List<UUID> ids = projectIds.stream().distinct().toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        try (Connection connection = database.openConnection();
             PreparedStatement projectsStatement = connection.prepareStatement("""
                     SELECT id, name, root_path, source_type, last_indexed_at, index_status
                     FROM projects WHERE id IN (SELECT value FROM json_each(?))
                     """);
             PreparedStatement languagesStatement = connection.prepareStatement("""
                     SELECT project_id, language AS value FROM project_languages
                     WHERE project_id IN (SELECT value FROM json_each(?))
                     ORDER BY project_id, language
                     """);
             PreparedStatement technologiesStatement = connection.prepareStatement("""
                     SELECT project_id, technology AS value FROM project_technologies
                     WHERE project_id IN (SELECT value FROM json_each(?))
                     ORDER BY project_id, technology
                     """)) {
            // Un même snapshot pour les descripteurs et leurs métadonnées.
            connection.setAutoCommit(false);
            Map<UUID, ProjectDescriptor> found = new LinkedHashMap<>();
            for (int offset = 0; offset < ids.size(); offset += 500) {
                List<UUID> batch = ids.subList(offset, Math.min(offset + 500, ids.size()));
                // Un UUID ne contient aucun caractère à échapper en JSON.
                // La liste reste un paramètre lié, jamais une partie du SQL.
                String requestedIds = batch.stream().map(UUID::toString)
                        .collect(Collectors.joining("\",\"", "[\"", "\"]"));
                List<ProjectRow> rows = new ArrayList<>();
                projectsStatement.setString(1, requestedIds);
                try (ResultSet results = projectsStatement.executeQuery()) {
                    while (results.next()) {
                        rows.add(projectRow(results));
                    }
                }
                languagesStatement.setString(1, requestedIds);
                Map<UUID, Set<String>> languages = loadAllValues(languagesStatement);
                technologiesStatement.setString(1, requestedIds);
                Map<UUID, Set<String>> technologies = loadAllValues(technologiesStatement);
                for (ProjectRow row : rows) {
                    found.put(row.id(), row.toDescriptor(
                            languages.getOrDefault(row.id(), Set.of()),
                            technologies.getOrDefault(row.id(), Set.of())));
                }
            }
            connection.commit();
            return ids.stream().map(found::get).filter(Objects::nonNull).toList();
        } catch (SQLException exception) {
            throw new PersistenceException("Impossible de lire les projets demandés", exception);
        }
    }

    @Override
    public Optional<ProjectDescriptor> findByRootPath(Path rootPath) {
        String normalizedPath = rootPath.toAbsolutePath().normalize().toString();
        return findOne("SELECT * FROM projects WHERE root_path = ?", normalizedPath);
    }

    @Override
    public List<ProjectDescriptor> findAll() {
        try (Connection connection = database.openConnection()) {
            List<ProjectRow> rows = loadProjectRows(connection);
            if (rows.isEmpty()) {
                return List.of();
            }

            Map<UUID, Set<String>> languages = loadAllLanguages(connection);
            Map<UUID, Set<String>> technologies = loadAllTechnologies(connection);

            List<ProjectDescriptor> projects = new ArrayList<>(rows.size());
            for (ProjectRow row : rows) {
                projects.add(row.toDescriptor(
                        languages.getOrDefault(row.id(), Set.of()),
                        technologies.getOrDefault(row.id(), Set.of())));
            }
            return List.copyOf(projects);
        } catch (SQLException exception) {
            throw new PersistenceException("Impossible de lire le registre des projets", exception);
        }
    }

    /**
     * Les clés étrangères en cascade suppriment les faits du projet. Les triggers de V008 ne font que
     * mettre en attente ses entrées FTS5 jusqu'à la prochaine génération d'index : le signal les purge
     * dans la même transaction, sans attendre l'indexation d'un autre projet.
     */
    @Override
    public boolean delete(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        try {
            return database.writeTransaction("delete project " + projectId, connection -> {
                try (PreparedStatement deletion = connection.prepareStatement(
                             "DELETE FROM projects WHERE id = ?");
                     PreparedStatement projectionFlush = connection.prepareStatement(
                             "UPDATE search_projection_flush_signal SET sequence = sequence + 1 WHERE id = 1")) {
                    deletion.setString(1, projectId.toString());
                    if (deletion.executeUpdate() == 0) {
                        return false;
                    }
                    projectionFlush.executeUpdate();
                    return true;
                }
            });
        } catch (SQLException exception) {
            throw new PersistenceException("Impossible de retirer le projet " + projectId, exception);
        }
    }

    private Optional<ProjectDescriptor> findOne(String sql, String value) {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, value);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapProject(connection, resultSet));
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Impossible de lire le registre des projets", exception);
        }
    }

    private static Optional<ProjectDescriptor> findByRootPath(Connection connection, Path rootPath)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM projects WHERE root_path = ?")) {
            statement.setString(1, rootPath.toAbsolutePath().normalize().toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapProject(connection, resultSet));
            }
        }
    }

    private static int upsertProject(Connection connection, ProjectDescriptor project) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    root_path = excluded.root_path,
                    source_type = excluded.source_type,
                    last_indexed_at = excluded.last_indexed_at,
                    index_status = excluded.index_status
                ON CONFLICT(root_path) DO NOTHING
                """)) {
            statement.setString(1, project.id().toString());
            statement.setString(2, project.name());
            statement.setString(3, project.rootPath().toAbsolutePath().normalize().toString());
            statement.setString(4, project.sourceType().name());
            if (project.lastIndexedAt() == null) {
                statement.setNull(5, Types.VARCHAR);
            } else {
                statement.setString(5, project.lastIndexedAt().toString());
            }
            statement.setString(6, project.indexStatus().name());
            return statement.executeUpdate();
        }
    }

    private static void replaceLanguages(Connection connection, UUID projectId, Set<String> values)
            throws SQLException {
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM project_languages WHERE project_id = ?");
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO project_languages(project_id, language) VALUES (?, ?)")) {
            replaceValues(delete, insert, projectId, values);
        }
    }

    private static void replaceTechnologies(Connection connection, UUID projectId, Set<String> values)
            throws SQLException {
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM project_technologies WHERE project_id = ?");
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO project_technologies(project_id, technology) VALUES (?, ?)")) {
            replaceValues(delete, insert, projectId, values);
        }
    }

    private static void replaceValues(
            PreparedStatement delete,
            PreparedStatement insert,
            UUID projectId,
            Set<String> values) throws SQLException {
        delete.setString(1, projectId.toString());
        delete.executeUpdate();
        if (values.isEmpty()) {
            return;
        }
        for (String value : values) {
            insert.setString(1, projectId.toString());
            insert.setString(2, value);
            insert.addBatch();
        }
        insert.executeBatch();
    }

    private static ProjectDescriptor mapProject(Connection connection, ResultSet resultSet) throws SQLException {
        ProjectRow row = projectRow(resultSet);
        return row.toDescriptor(
                loadLanguages(connection, row.id()),
                loadTechnologies(connection, row.id()));
    }

    private static List<ProjectRow> loadProjectRows(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM projects ORDER BY name, root_path");
             ResultSet resultSet = statement.executeQuery()) {
            List<ProjectRow> rows = new ArrayList<>();
            while (resultSet.next()) {
                rows.add(projectRow(resultSet));
            }
            return List.copyOf(rows);
        }
    }

    private static ProjectRow projectRow(ResultSet resultSet) throws SQLException {
        String indexedAt = resultSet.getString("last_indexed_at");
        return new ProjectRow(
                UUID.fromString(resultSet.getString("id")),
                resultSet.getString("name"),
                Path.of(resultSet.getString("root_path")),
                ProjectSourceType.valueOf(resultSet.getString("source_type")),
                indexedAt == null ? null : Instant.parse(indexedAt),
                IndexStatus.valueOf(resultSet.getString("index_status")));
    }

    private static Set<String> loadLanguages(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT language FROM project_languages WHERE project_id = ? ORDER BY language")) {
            return loadValues(statement, projectId);
        }
    }

    private static Set<String> loadTechnologies(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT technology FROM project_technologies WHERE project_id = ? ORDER BY technology")) {
            return loadValues(statement, projectId);
        }
    }

    private static Set<String> loadValues(PreparedStatement statement, UUID projectId) throws SQLException {
        statement.setString(1, projectId.toString());
        try (ResultSet resultSet = statement.executeQuery()) {
            Set<String> values = new LinkedHashSet<>();
            while (resultSet.next()) {
                values.add(resultSet.getString(1));
            }
            return Set.copyOf(values);
        }
    }

    private static Map<UUID, Set<String>> loadAllLanguages(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT project_id, language AS value
                FROM project_languages
                ORDER BY project_id, language
                """)) {
            return loadAllValues(statement);
        }
    }

    private static Map<UUID, Set<String>> loadAllTechnologies(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT project_id, technology AS value
                FROM project_technologies
                ORDER BY project_id, technology
                """)) {
            return loadAllValues(statement);
        }
    }

    private static Map<UUID, Set<String>> loadAllValues(PreparedStatement statement) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            Map<UUID, LinkedHashSet<String>> mutable = new LinkedHashMap<>();
            while (resultSet.next()) {
                UUID projectId = UUID.fromString(resultSet.getString("project_id"));
                mutable.computeIfAbsent(projectId, ignored -> new LinkedHashSet<>())
                        .add(resultSet.getString("value"));
            }
            Map<UUID, Set<String>> immutable = new LinkedHashMap<>();
            mutable.forEach((projectId, values) -> immutable.put(projectId, Set.copyOf(values)));
            return Map.copyOf(immutable);
        }
    }

    private record ProjectRow(
            UUID id,
            String name,
            Path rootPath,
            ProjectSourceType sourceType,
            Instant lastIndexedAt,
            IndexStatus indexStatus) {

        ProjectDescriptor toDescriptor(Set<String> languages, Set<String> technologies) {
            return new ProjectDescriptor(
                    id,
                    name,
                    rootPath,
                    sourceType,
                    languages,
                    technologies,
                    lastIndexedAt,
                    indexStatus);
        }
    }
}
