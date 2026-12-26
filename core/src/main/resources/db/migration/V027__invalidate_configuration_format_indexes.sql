-- La politique secret-redaction-v14 masque des valeurs que secret-redaction-v13 laissait en clair : paire
-- nom et valeur (YAML, JSON, attributs XML), scalaire YAML de bloc, heredoc, triple quote sur plusieurs
-- lignes, continuation de ligne, ENV, ARG, #define, ?=, default d'un bloc Terraform variable, curl -u et
-- ConvertTo-SecureString. Les termes lexicaux et les embeddings existants peuvent contenir ces valeurs en
-- clair. Conserver les faits canoniques ; imposer le rebuild normal des dérivés.
INSERT OR IGNORE INTO project_index_generations(project_id, generation)
SELECT id, 0 FROM projects;

UPDATE project_index_generations
SET generation = generation + 1
WHERE project_id IN (SELECT id FROM projects);

UPDATE projects
SET index_status = 'NOT_INDEXED', last_indexed_at = NULL
WHERE id IN (SELECT project_id FROM project_index_generations);
