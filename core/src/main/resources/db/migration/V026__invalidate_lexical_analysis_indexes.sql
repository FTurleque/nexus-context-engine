-- L'index lexical et la requête sont analysés sans signes diacritiques (lexical-analysis-v1) : « rédaction »
-- et « redaction » sont le même terme. Un index construit avec l'analyse précédente garde des termes accentués
-- qu'une requête pliée ne retrouve pas. Conserver les faits canoniques ; imposer le rebuild normal des dérivés.
INSERT OR IGNORE INTO project_index_generations(project_id, generation)
SELECT id, 0 FROM projects;

UPDATE project_index_generations
SET generation = generation + 1
WHERE project_id IN (SELECT id FROM projects);

UPDATE projects
SET index_status = 'NOT_INDEXED', last_indexed_at = NULL
WHERE id IN (SELECT project_id FROM project_index_generations);
