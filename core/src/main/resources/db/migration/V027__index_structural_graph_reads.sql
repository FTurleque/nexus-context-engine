-- Le voisinage structurel (BE-0098) lit les relations d'un fichier par genre puis par cible : cet index
-- donne l'ordre de lecture, donc une page reprend après la dernière cible sans relire ni trier.
CREATE INDEX IF NOT EXISTS idx_symbol_relations_file_kind_target
    ON symbol_relations(file_id, kind, target_ref);
