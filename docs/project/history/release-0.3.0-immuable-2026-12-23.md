# Version finale `0.3.0` immuable (2026-12-23)

Relevé de la tâche 3.1 du changement OpenSpec `sprint-15-release-latest-apres-immuable` (`AUD-DEP-38`), scénario « Version finale immuable » : première version finale dont le badge Latest est posé après le contrôle d'immuabilité, lue par `gh api` le 2026-12-23 à 01:05 UTC. Le scénario « Pré-version » est couvert par [release-0.3.0-rc.1-immuable-2026-12-22.md](release-0.3.0-rc.1-immuable-2026-12-22.md).

## Version publiée

| Élément | Valeur |
|---|---|
| Tag | `v0.3.0`, objet tag `250d778be6c00869f6cec5aec5eef730419ab559` |
| Commit de `main` | `c0c5a516f2e079e32d73fd9be0a5a39272a9453d` (FTurleque/nexus-context-engine#470) |
| Run `release.yml` | [51211987315](https://github.com/FTurleque/nexus-context-engine/actions/runs/51211987315), tentative 2, conclusion `success` |
| Release | [v0.3.0](https://github.com/FTurleque/nexus-context-engine/releases/tag/v0.3.0), publiée le 2026-12-23T01:04:16Z |
| Image | `ghcr.io/fturleque/nexus-context-engine:0.3.0`, digest `sha256:05d96b00cfd9b10b1f535a7320b2e1029a81aedba74c2ff172f377f83a39fa80` |

La tentative 1 a échoué dans le job « Full Lucene lifecycle release gate / ABBA lifecycle benchmark (linux) » : Maven Central a répondu HTTP 429 aux dépendances, avant toute mesure. Le job de publication n'a pas démarré. La relance des jobs échoués du même run, sur le même tag, a réussi.

## Immuabilité et badge Latest

```text
$ gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'
{"immutable":true,"tag_name":"v0.3.0"}
```

Journal du job « Publish immutable release » (heures UTC) :

```text
01:04:17.476 Published complete immutable GitHub Release: v0.3.0
01:04:17.788 GitHub Release v0.3.0 is immutable.
01:04:19.085 GitHub Release v0.3.0 is now the latest release.
01:04:20.875 pushing sha256:05d96b00cfd9b10b1f535a7320b2e1029a81aedba74c2ff172f377f83a39fa80 to ghcr.io/fturleque/nexus-context-engine:latest
```

La lecture du champ `immutable` précède la pose du badge, et le tag d'image `latest` se déplace en dernier. Les tags d'image `latest` et `0.3.0` portent le même digest.

## Assets et provenance

La release contient neuf assets, dont :

| Asset | SHA-256 |
|---|---|
| `NEXUS-0.3.0-windows-x64-setup.exe` | `0cf97296aac4df1af0534ca2e6d364953849e1cb1e5ef35c6364adaea894238c` |
| `nexus-context-engine-0.3.0-windows-x64.zip` | `80926e8bd828037f8238da7f522757ff96371ec8c50b452955be9e1ad07368fe` |

- **Image** : `gh attestation verify` réussit pour `0.3.0` et `latest`, signataire `.github/workflows/release.yml@refs/tags/v0.3.0`, commit source `c0c5a516f2e079e32d73fd9be0a5a39272a9453d`.
- **ZIP et `setup.exe`** : l'attestation de provenance enregistrée par GitHub pour chacun de ces SHA-256 nomme le même workflow, le même tag et le même commit. L'étape « Verify Windows asset attestations before upload » du job de publication a réussi ; les fichiers n'ont pas été téléchargés pour ce relevé.
