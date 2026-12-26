-- Le voisinage structurel (BE-0098) lit les relations d'un fichier par genre puis par cible : cet index
-- donne l'ordre de lecture, donc une page reprend après la dernière cible sans relire ni trier.
CREATE INDEX IF NOT EXISTS idx_symbol_relations_file_kind_target
    ON symbol_relations(file_id, kind, target_ref);
-- idx_symbol_relations_file_provider (V012) ne servait que des recherches par file_id : la suppression
-- des relations d'un fichier et la cascade de clé étrangère. Le nouvel index les sert par sa première
-- colonne ; les relations d'un fichier sont bornées, donc filtrer source_provider reste peu coûteux.
-- Garder les deux ralentirait le peuplement de plus de 20 %.
DROP INDEX IF EXISTS idx_symbol_relations_file_provider;
