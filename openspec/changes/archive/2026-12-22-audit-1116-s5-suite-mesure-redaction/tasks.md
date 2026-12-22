# Tasks

## 1. Mesure

- [x] 1.1 `AUD-PRF-03` — Construire les deux JAR (`0234472f^`, `0234472f`) et exporter le corpus sous `target/` ; vérifier : empreintes SHA-256 des JAR, taille et nombre de fichiers du corpus consignés
- [x] 1.2 `AUD-PRF-03` — Exécuter le protocole de `design.md` (une paire de chauffe, dix paires alternées) ; vérifier : vingt rapports d'indexation complets, même nombre de fichiers indexés dans chacun

## 2. Documentation durable

- [x] 2.1 `AUD-PRF-03` — Écrire le relevé daté dans `docs/project/history/` et l'ajouter à son `README.md` : protocole, machine, valeurs, verdict, limite de `portfolio.totalFullIndexMs` ; vérifier : `bash .claude/scripts/contracts.sh`, liens relatifs valides
- [x] 2.2 Retirer les worktrees et dossiers de mesure ; vérifier : `git worktree list`
