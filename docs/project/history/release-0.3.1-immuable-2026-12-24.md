# Version finale `0.3.1` immuable (2026-12-24)

Relevé de la publication de la version corrective `0.3.1`, lue par `gh api` le 2026-12-24 (heures UTC). Elle n'a pas de pré-version : la chaîne de release est celle de la [version 0.3.0](release-0.3.0-immuable-2026-12-23.md).

## Version publiée

| Élément | Valeur |
|---|---|
| Tag | `v0.3.1`, objet tag `eeb88a75d21ad8071431488e9a7e61f16b4e4cac` |
| Commit de `main` | `281c0f8079e4d98b1c854f4c79120af2712e3f3f` (FTurleque/nexus-context-engine#478) |
| Run `release.yml` | [51467819704](https://github.com/FTurleque/nexus-context-engine/actions/runs/51467819704), tentative 2, conclusion `success` |
| Release | [v0.3.1](https://github.com/FTurleque/nexus-context-engine/releases/tag/v0.3.1), publiée le 2026-12-24T00:11:57Z |
| Image | `ghcr.io/fturleque/nexus-context-engine:0.3.1`, digest `sha256:370673414700436b0c00039229b2320fb4ceabd5d87544a332b287ec48d6f61f` |

Les sept runs post-merge du commit étaient verts avant la pose du tag. Le ruleset « Protect tags » a accepté la création du tag par le contournement administrateur.

## Tentative 1 : refus de Maven Central

La tentative 1 (2026-12-23T23:54:04Z) a échoué dans deux jobs, sur des réponses HTTP 429 de Maven Central :

| Job | Téléchargement refusé |
|---|---|
| « OSV release gate / Build aggregate reactor SBOM » | BOM importés par `pom.xml` (Jackson, Micrometer, Quarkus, MCP), après les reprises de Maven |
| « Docker distribution release gate / Docker CLI MCP REST parity and supply chain » | archive Maven demandée par `mvnw` pendant le build de l'image, après les reprises de `curl` |

Le job de publication n'a pas démarré et aucune release n'existait. La relance des jobs échoués du même run, sur le même tag, a commencé le 2026-12-24T00:07:03Z et a réussi (cas 1 de la [reprise d'une release échouée](../../developer/release-and-recovery.md#reprise-dune-release-échouée)).

## Immuabilité et badge Latest

```text
$ gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'
{"immutable":true,"tag_name":"v0.3.1"}
```

Journal du job « Publish immutable release » (heures UTC) :

```text
00:11:58.917 Published complete immutable GitHub Release: v0.3.1
00:11:59.256 GitHub Release v0.3.1 is immutable.
00:12:00.514 GitHub Release v0.3.1 is now the latest release.
00:12:02.419 pushing sha256:370673414700436b0c00039229b2320fb4ceabd5d87544a332b287ec48d6f61f to ghcr.io/fturleque/nexus-context-engine:latest
```

La lecture du champ `immutable` précède la pose du badge, et le tag d'image `latest` se déplace en dernier. Les tags d'image `0.3.1`, `sha-281c0f8079e4d98b1c854f4c79120af2712e3f3f` et `latest` portent le même digest.

## Assets et provenance

La release contient neuf assets, dont :

| Asset | SHA-256 |
|---|---|
| `NEXUS-0.3.1-windows-x64-setup.exe` | `03de81723085b6bd349788285cd958eb24ca4cac04ac61f9c08468159d55acbf` |
| `nexus-context-engine-0.3.1-windows-x64.zip` | `0afd86530ffae8efc4969899635424afd8bbe560d7abbdf76d0406796cebbba2` |

- **Image** : `gh attestation verify` réussit pour `0.3.1` et `latest`, signataire `.github/workflows/release.yml@refs/tags/v0.3.1`, commit source `281c0f8079e4d98b1c854f4c79120af2712e3f3f`.
- **ZIP et `setup.exe`** : l'attestation de provenance enregistrée par GitHub pour chacun de ces SHA-256 nomme le même workflow, le même tag et le même commit. L'étape « Verify Windows asset attestations before upload » du job de publication a réussi ; les fichiers n'ont pas été téléchargés pour ce relevé.
