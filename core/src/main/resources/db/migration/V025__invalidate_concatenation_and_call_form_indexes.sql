-- La politique secret-redaction-v13 masque des valeurs que secret-redaction-v12 laissait en clair :
-- suite d'une concaténation derrière un opérande non littéral ou sur la ligne suivante, arguments d'un
-- appel comme HTTPBasicAuth (AUD-SEC-15), mot de passe d'une URL sans utilisateur (AUD-SEC-16),
-- SET PASSWORD FOR, chaîne E'…', clé constante, putIfAbsent, Map.entry, infixe to et second argument
-- sur la ligne suivante (AUD-SEC-17). Les termes lexicaux et les embeddings existants peuvent contenir
-- ces valeurs en clair. Conserver les faits canoniques ; imposer le rebuild normal des dérivés.
INSERT OR IGNORE INTO project_index_generations(project_id, generation)
SELECT id, 0 FROM projects;

UPDATE project_index_generations
SET generation = generation + 1
WHERE project_id IN (SELECT id FROM projects);

UPDATE projects
SET index_status = 'NOT_INDEXED', last_indexed_at = NULL
WHERE id IN (SELECT project_id FROM project_index_generations);
