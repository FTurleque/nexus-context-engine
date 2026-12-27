## REMOVED Requirements

### Requirement: Les cycles de packages ne peuvent que décroître
**Reason**: elle demande de comparer les cycles à une baseline versionnée. L'exigence « Le graphe des packages du cœur est acyclique » refuse tout cycle, sans baseline tolérée. Les deux ne peuvent pas être vraies ensemble, et le graphe est acyclique depuis le sprint 7.
**Migration**: le scénario « Nouveau cycle » est couvert par « Cycle introduit » de l'exigence « Le graphe des packages du cœur est acyclique ». Le scénario « Cycle cassé sans mise à jour de la baseline » n'a plus d'objet. Le fichier `core/src/test/resources/architecture/package-cycles.txt` reste vide, ce que `CoreArchitectureTest#cycleBaselineIsEmpty` vérifie.
