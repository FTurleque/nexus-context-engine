-- La politique secret-redaction-v15 masque des valeurs que secret-redaction-v14 laissait en clair : noms de
-- phrase de passe, de clé et pluriels composés, option en élément de liste, liste, valeur non citée au-delà
-- de ses séparateurs, tableau et déclaration typée, accent grave, nouvelles familles de jetons, webhook
-- Discord et signature d'URL. Les termes lexicaux et les embeddings existants peuvent contenir ces valeurs
-- en clair. Conserver les faits canoniques ; imposer le rebuild normal des dérivés.
INSERT OR IGNORE INTO project_index_generations(project_id, generation)
SELECT id, 0 FROM projects;

UPDATE project_index_generations
SET generation = generation + 1
WHERE project_id IN (SELECT id FROM projects);

UPDATE projects
SET index_status = 'NOT_INDEXED', last_indexed_at = NULL
WHERE id IN (SELECT project_id FROM project_index_generations);
