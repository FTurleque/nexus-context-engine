-- AUD-PRF-01 : la recherche courte sert l'égalité et le préfixe du nom en minuscules par ces index ;
-- SqliteSymbolSearch choisit l'un ou l'autre selon la part du projet, comme V015 et V017. Aucun rebuild.
CREATE INDEX IF NOT EXISTS idx_symbols_lower_name
    ON symbols(LOWER(name));

CREATE INDEX IF NOT EXISTS idx_symbols_file_lower_name
    ON symbols(file_id, LOWER(name));
