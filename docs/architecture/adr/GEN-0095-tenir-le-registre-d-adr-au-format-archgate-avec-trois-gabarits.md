---
id: GEN-0095
title: "Tenir le registre d'ADR au format Archgate, avec trois gabarits et l'archive dans l'historique du projet"
domain: general
rules: true
files: ["docs/architecture/adr/**", "docs/project/history/adr/**", ".archgate/**"]
---

# Tenir le registre d'ADR au format Archgate, avec trois gabarits et l'archive dans l'historique du projet

## Context

Un ADR est lu par trois publics : une personne qui cherche pourquoi un choix a été fait, l'index arc42 (section 9) et les agents, à qui `archgate review-context` donne les seules sections `Decision` et `Do's and Don'ts`. Le registre doit donner aux trois un texte court, au plan prévisible, sans second fichier à synchroniser.

Archgate impose un en-tête YAML en ligne 1 (`id`, `title`, `domain`, `rules`, `files` facultatif) et nomme un ADR `{ID}-{slug}.md`. Il lit tous les fichiers du dossier configuré, mais pas ses sous-dossiers.

Les numéros des ADR sont cités par la documentation, les hooks, les workflows et les corpus de tests sémantiques : les changer casserait ces références. Les ADR remplacés gardent une valeur d'historique, mais ne font plus autorité.

### Critères de décision

1. Un lecteur ou un agent trouve la règle en vigueur, et elle seule, dans le registre. Ce critère prime.
2. La longueur d'un ADR suit l'enjeu de la décision.
3. Les identifiants et le sens des décisions acceptées restent stables.

### Alternatives

- **Un gabarit unique** — une décision locale y prend la même longueur qu'une migration risquée, ou une décision risquée y perd sa réversibilité et son suivi. Analyse du 2026-12-22.
- **Statut et date en liste sous le titre** — hors des sections qu'Archgate donne aux agents, qui ne voient donc pas si la règle est proposée ou acceptée. Format de GEN-0057, écarté le 2026-12-22.
- **Archive dans un sous-dossier du registre** — mêle des textes sans autorité aux décisions en vigueur, alors que `docs/project/history/` conserve déjà les relevés figés. Emplacement de GEN-0057, écarté par le propriétaire le 2026-12-22.
- **Identifiants `ADR-NNNN`, ou numérotation par domaine (`ARCH-001`)** — le premier sort de la convention Archgate, la seconde renumérote tout le registre. Étudiées à l'époque de GEN-0057.

## Decision

**Statut : acceptée (2026-12-22).** Responsable : propriétaire du dépôt.

Le registre suit le format Archgate, avec un plan commun décliné en trois gabarits, et ne contient que les décisions proposées ou acceptées. C'est la seule option qui montre aux agents le statut et la règle ensemble et qui écarte les textes sans autorité.

1. **Registre.** `docs/architecture/adr/` est le registre unique. `.archgate/config.json` y pointe (`paths.adrs`) et déclare le domaine `security` (`SEC`) et la base `origin/main`. `.archgate/adrs/` ne contient que `.gitkeep`.
2. **Identité.** Un ADR s'appelle `{PRÉFIXE}-{NNNN}-{slug}.md` et porte `id: {PRÉFIXE}-{NNNN}`. Le préfixe est celui du domaine (`ARCH`, `BE`, `DATA`, `GEN`, `SEC`). Le numéro, unique dans le registre et l'archive, suit le dernier attribué et n'est jamais changé ni réutilisé. Le slug est en français, en kebab-case sans accents. Le titre `#` est égal au `title`.
3. **Plan.** Un ADR contient, dans cet ordre, `Context`, `Decision`, `Do's and Don'ts`, `Consequences`, `Compliance and Enforcement` et `References`, avec les sous-sections de son gabarit. `Decision` s'ouvre par `**Statut : <proposée | acceptée> (<AAAA-MM-JJ>).**`. Le texte est en français.
4. **Niveau.** Le gabarit est le plus court qui suffit : `adr-light.md` pour un impact circonscrit au retour simple, `template.md` (Standard) pour plusieurs modules ou plusieurs alternatives sérieuses, `adr-extended.md` pour une migration difficile à inverser, un risque majeur ou un engagement transverse. En cas de doute, le risque prime sur la longueur.
5. **Stabilité.** Le sens d'un ADR accepté ne change pas. Une clarification est admise si qui appliquait l'ancien texte applique le nouveau sans rien changer. Une décision changée, même en partie, donne un ADR consolidé qui remplace l'ancien. Seule une personne accepte un ADR.
6. **Honnêteté.** Une alternative ou un critère absent des sources de l'époque est daté du jour de son analyse. Un écart entre décision et code s'écrit, daté, dans `### Écarts constatés` sous `Compliance and Enforcement`.
7. **Archive.** Un ADR remplacé, rejeté ou reclassé part dans `docs/project/history/adr/`, sous son nom, avec un bandeau vers son remplaçant. Il n'est jamais supprimé.
8. **Règles.** Une règle Archgate vit à côté de son ADR (`{même nom}.rules.ts`, `rules: true`), a été vue en échec sur une violation et complète les tests, contrats et hooks sans les remplacer.

Périmètre : `docs/architecture/adr/`, `docs/project/history/adr/`, `.archgate/`. Hors périmètre : le contenu des ADR archivés, qui gardent le format de leur date.

## Do's and Don'ts

### Do

- Copier le gabarit du niveau choisi, prendre le numéro suivant (archive comprise) et garder l'en-tête YAML en ligne 1.
- Ouvrir `Decision` par le statut et la date.
- Ajouter chaque ADR à l'index `README.md` et à `docs/architecture/arc42/09-decisions.md`.
- Remplacer par un ADR consolidé toute décision modifiée, même en partie, et archiver l'ancienne dans `docs/project/history/adr/`.
- Tirer `Do's and Don'ts` et `Compliance and Enforcement` du seul texte de la décision et des contrôles qui existent.

### Don't

- Ne pas renuméroter un ADR ni réutiliser un numéro.
- Ne pas laisser un ADR amendé actif à côté de son amendement, ni un ADR archivé dans le registre.
- Ne pas modifier une décision acceptée pour la faire coïncider avec le code : consigner l'écart.
- Ne pas inventer une alternative, un critère ou une mesure.
- Ne pas utiliser `archgate init` ni `archgate adr create`, et ne rien ajouter dans `.archgate/adrs/`.
- Ne pas déclarer `rules: true` sans règle compagnon vue en échec.
- Ne pas supprimer un ADR, même remplacé.

## Consequences

### Positive

- Le registre ne contient que des décisions qui font autorité ou attendent un arbitrage.
- Les agents reçoivent le statut avec la règle ; un lecteur trouve chaque information à la même place.
- Les numéros et les noms de fichiers cités ailleurs restent valides.

### Negative

- Les titres de section sont en anglais dans des documents en français.
- `README.md` n'a pas d'en-tête : Archgate le signale comme non lu, ce qui interdit le mode `--strict`.
- Une règle bornée par `files` n'est exécutée par `archgate check` que si un fichier de son périmètre a changé, ou sur un arbre propre égal à la base.
- Une règle recopie les fonctions communes, car le scanner d'Archgate refuse tout import local.

### Risks

- Une nouvelle version d'Archgate change le schéma des en-têtes : contrôler `archgate adr list` à chaque montée de version ; réévaluer le format si un ADR n'est plus lu.
- Une clarification déforme une décision : la relire contre la version précédente ; en cas de doute, écrire un ADR de remplacement.

### Réversibilité

Le changement ne touche que de la documentation : un retour se fait par Git, au prix d'une nouvelle mise en forme des ADR actifs et de la correction des liens.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.rules.ts`, lancée par `archgate check` : nom, `id` et préfixe (`adr-id-matches-file-name`), numéro unique archive comprise (`adr-number-is-unique`), index (`adr-listed-in-index`), titre (`adr-heading-matches-title`), sections et ordre (`adr-has-template-sections`), statut en tête de décision (`adr-status-opens-decision`), `.archgate/adrs/` vide (`archgate-adrs-holds-only-gitkeep`), copies conformes de `gabarit/fonctions-communes.ts` (`rule-helpers-match-template`).
- Hook `.claude/hooks/guard-edit.ps1` : confirmation avant de modifier un ADR accepté ou archivé ; tests dans `.claude/hooks/tests/Test-Hooks.ps1`.
- `archgate adr list` : un ADR absent de la liste a un en-tête invalide.

### Manual Enforcement

- La revue vérifie le niveau du gabarit, l'origine des alternatives, le sens inchangé d'un ADR clarifié et la mise à jour de `09-decisions.md`.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 9, décisions](../arc42/09-decisions.md).
- Étude ou PR : [index du registre](README.md), gabarits [Light](gabarit/adr-light.md), [Standard](gabarit/template.md) et [Extended](gabarit/adr-extended.md) ; [GEN-0089](GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md) (base `origin/main`) ; documentation Archgate `reference/configuration` et `reference/adr-schema` ; MINOS, GEN-0073 (modèle de la convention).
- Remplace : [GEN-0057](../../project/history/adr/GEN-0057-tenir-le-registre-d-adr-au-format-archgate.md) · Remplacé par : —
