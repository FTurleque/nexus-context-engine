-- La politique secret-redaction-v12 masque des affectations que secret-redaction-v11 laissait en clair :
-- clé placée en tête d'une chaîne citée (AUD-SEC-01), clé camelCase, indice cité, second argument de
-- put, setProperty et setenv, littéral SQL de mot de passe (AUD-SEC-02), valeur triple-quotée, concaténée
-- ou parenthésée (AUD-SEC-03), mot de passe d'URL court ou contenant @ (AUD-SEC-04), clés AccountKey et
-- SharedAccessKey, jetons hf_, SG. et ya29., webhook Slack et lignes privées d'une clé PuTTY
-- (AUD-SEC-05). Les termes lexicaux et les embeddings existants peuvent contenir ces valeurs en clair.
-- Conserver les faits canoniques ; imposer le rebuild normal des dérivés.
INSERT OR IGNORE INTO project_index_generations(project_id, generation)
SELECT id, 0 FROM projects;

UPDATE project_index_generations
SET generation = generation + 1
WHERE project_id IN (SELECT id FROM projects);

UPDATE projects
SET index_status = 'NOT_INDEXED', last_indexed_at = NULL
WHERE id IN (SELECT project_id FROM project_index_generations);
