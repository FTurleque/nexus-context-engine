-- AUD-PRF-01 : une requête de moins de trois points de code parcourait tous les symboles du projet
-- (filtre LIKE '%x%' sur le nom et le nom qualifié, plan idx_symbols_file_fuzzy_prefilter (file_id=?)
-- puis tri temporaire) : environ 0,7 s par terme à 1 million de symboles. La recherche courte ne
-- retient plus que l'égalité et le préfixe du nom en minuscules, ce qu'un index sur LOWER(name) sert
-- par égalité ou par intervalle.
-- Deux index, choisis par SqliteSymbolSearch selon la part du projet dans la base, comme le préfiltre
-- approché (V015, V017) :
--   idx_symbols_lower_name       (LOWER(name))          projet qui tient au moins la moitié des fichiers
--   idx_symbols_file_lower_name  (file_id, LOWER(name)) projet minoritaire : son coût ne dépend pas des autres
-- Aucune donnée canonique, aucune génération et aucun statut de projet ne sont modifiés :
-- aucun rebuild n'est imposé. La création des index est proportionnelle au nombre de symboles.
CREATE INDEX IF NOT EXISTS idx_symbols_lower_name
    ON symbols(LOWER(name));

CREATE INDEX IF NOT EXISTS idx_symbols_file_lower_name
    ON symbols(file_id, LOWER(name));
