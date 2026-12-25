-- Le voisinage structurel (BE-0098) lit les relations d'un fichier par genre puis par cible : cet index
-- donne l'ordre de lecture, donc une page reprend après la dernière cible sans relire ni trier.
CREATE INDEX IF NOT EXISTS idx_symbol_relations_file_kind_target
    ON symbol_relations(file_id, kind, target_ref);

-- Une relation dont le fichier porteur définit lui-même la cible est interne. Cet index répond par une
-- recherche, quel que soit le nombre de définitions homonymes dans les autres fichiers.
-- Aucune donnée canonique, aucune génération et aucun statut ne changent : aucun rebuild.
CREATE INDEX IF NOT EXISTS idx_symbols_file_qualified_name
    ON symbols(file_id, qualified_name);
