# Tasks

La porte est fermée : aucun cas réel ne remplit les quatre conditions de `design.md`. Le change se clôt sans code.

- [ ] 1.1 Noter dans `docs/architecture/risks/register.md` la date et les cas examinés pour JDT LS, SCIP et MINOS (issues #151 et #51, audits du 17/10 et du 16/11/2026, fixture `NonCooperativeTaskSupport`), et garder la ligne « Mieux isoler les outils externes » de `docs/project/governance/ROADMAP.md` avec sa condition ; vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 1.2 Vérifier que la capacité non construite n'entre pas dans les spécifications de référence ; vérifier : `openspec/specs/external-tool-isolation` n'existe pas

## Workflow follow-up

- Archiver avec `openspec archive isoler-les-outils-externes --skip-specs --yes`.
