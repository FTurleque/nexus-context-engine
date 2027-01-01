# Version finale `0.4.0` immuable (2027-01-01)

Relevé de la publication de la version `0.4.0`, lue par `gh` et `docker buildx imagetools` le 2027-01-01 (heures UTC). Sa pré-version et l'essai de mise à niveau sont dans le [relevé de la 0.4.0-rc.1](prerelease-0.4.0-rc.1-immuable-2026-12-31.md).

## Version publiée

| Élément | Valeur |
|---|---|
| Tag | `v0.4.0`, objet tag `5b214228a88d81a16f8b6597198d2f0ee3aa91d8` |
| Commit de `main` | `2f8e60c7b3a09dd1c6aa8c0089d53ad662fcd06e` (FTurleque/nexus-context-engine#508) |
| Run `release.yml` | [53055543341](https://github.com/FTurleque/nexus-context-engine/actions/runs/53055543341), tentative 1, conclusion `success` |
| Release | [v0.4.0](https://github.com/FTurleque/nexus-context-engine/releases/tag/v0.4.0), publiée le 2027-01-01T00:08:48Z |
| Image | `ghcr.io/fturleque/nexus-context-engine:0.4.0`, digest `sha256:afb5ffec77820083f9619ea51e77dec23895800d6fd35b3b2a2bb55f0004adbb` |

Avant la pose du tag, les sept runs post-merge du commit étaient verts, ainsi que la [qualification sémantique `full`](https://github.com/FTurleque/nexus-context-engine/actions/runs/53044936545), lancée à la main sur ce commit : un changement de version seul ne la déclenche pas.

## Immuabilité et badge Latest

```text
$ gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'
{"immutable":true,"tag_name":"v0.4.0"}
```

Journal du job « Publish immutable release » (heures UTC) :

```text
00:08:49.099 Published complete immutable GitHub Release: v0.4.0
00:08:49.432 GitHub Release v0.4.0 is immutable.
00:08:50.635 GitHub Release v0.4.0 is now the latest release.
00:08:52.069 pushing sha256:afb5ffec77820083f9619ea51e77dec23895800d6fd35b3b2a2bb55f0004adbb to ghcr.io/fturleque/nexus-context-engine:latest
```

Les tags d'image `0.4.0` et `latest` portent le même digest. L'image déclare `JAVA_VERSION=jdk-21.0.13.1+2`.

## Assets et provenance

La release contient neuf assets, dont :

| Asset | SHA-256 |
|---|---|
| `NEXUS-0.4.0-windows-x64-setup.exe` | `680721111c08532b3d9b6096eb6e57374925b1d8f708b804b4e6132dd066929f` |
| `nexus-context-engine-0.4.0-windows-x64.zip` | `1e96707e73c1c05d4e679861db2c9b35fa3ee241dd2d06798fb3b0d5f16e52f5` |

- **Image** : `gh attestation verify` réussit pour ce digest, signataire `.github/workflows/release.yml` au tag `v0.4.0`.
- **ZIP et `setup.exe`** : l'attestation de provenance enregistrée par GitHub pour chacun de ces SHA-256 nomme le même workflow, le même tag et le même commit. L'étape « Verify Windows asset attestations before upload » appartient au job de publication, qui a réussi ; les fichiers n'ont pas été téléchargés pour ce relevé.
- **Installateur de la `0.4.0-rc.1`** : téléchargé sans être exécuté ; SHA-256 `8aa92be61b4798f6891f38c8b79f7b3c675ee79fc593f78b6737161bac83c7cf` conforme au fichier `.sha256`, et `gh attestation verify` réussi avec `release.yml` au tag `v0.4.0-rc.1`.

## Non vérifié

L'installation par `setup.exe`, Linux, macOS et l'exécution de l'image `0.4.0`.
