# Pré-version `0.3.0-rc.1` immuable (2026-12-22)

Première release publiée par le script qui pose le badge Latest après le contrôle d'immuabilité (`AUD-DEP-38`), lue par `gh api` le 2026-12-22 à 23:52 UTC. Ce relevé couvre le scénario « Pré-version » de la tâche 3.1 du changement OpenSpec `sprint-15-release-latest-apres-immuable` ; le scénario « Version finale immuable » demande une release finale.

## Pré-version publiée

| Élément | Valeur |
|---|---|
| Tag | `v0.3.0-rc.1`, objet tag `1e0fa156276af133aa38427e583a83f78a815df5` |
| Commit de `main` | `39fc24eba8d20159225dac4db855b2bb951978e4` (FTurleque/nexus-context-engine#469) |
| Run `release.yml` | [51198286463](https://github.com/FTurleque/nexus-context-engine/actions/runs/51198286463), tentative 2, conclusion `success` |
| Release | [v0.3.0-rc.1](https://github.com/FTurleque/nexus-context-engine/releases/tag/v0.3.0-rc.1), publiée le 2026-12-22T23:51:46Z |
| Image | `ghcr.io/fturleque/nexus-context-engine:0.3.0-rc.1`, digest `sha256:f15914401d1cfbb53f4f5589556e548d3a62152b7243c54402c66597b7738517` |

La tentative 1 a échoué dans le job « OSV release gate / Build aggregate reactor SBOM » : Maven Central a répondu HTTP 429 aux dépendances, avant toute compilation. Le job de publication n'a pas démarré. La relance des jobs échoués du même run, sur le même tag, a réussi (reprise d'un échec transitoire, `docs/developer/release-and-recovery.md`).

## Immuabilité et pré-version

```text
$ gh api repos/FTurleque/nexus-context-engine/releases/tags/v0.3.0-rc.1 --jq '{tag_name, immutable, prerelease, draft, published_at}'
{"draft":false,"immutable":true,"prerelease":true,"published_at":"2026-12-22T23:51:46Z","tag_name":"v0.3.0-rc.1"}
```

Assets de la release :

```text
NEXUS-0.3.0-rc.1-windows-x64-setup.exe
NEXUS-0.3.0-rc.1-windows-x64-setup.exe.sha256
nexus-context-engine-0.3.0-rc.1-windows-x64.zip
nexus-context-engine-0.3.0-rc.1-windows-x64.zip.sha256
nexus-image.cdx.json
nexus-windows-packaged.cdx.json
nexus-windows-trivy.cdx.json
trivy-image-vulnerabilities.json
trivy-windows-vulnerabilities.json
```

## `latest` inchangé

```text
$ gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'
{"immutable":true,"tag_name":"v0.2.1"}
```

Journal du job « Publish immutable release » :

```text
GitHub pre-release v0.3.0-rc.1 is never marked as the latest release.
Pre-release tag v0.3.0-rc.1: latest is left unchanged.
```

Les tags d'image `latest` et `0.2.1` portent le même digest, `sha256:4c99c2e80eaca1f5860f18fc5951c50aeb20d207a70c8099629f4d2314bf786b`.

## Provenance de l'image

```text
$ gh attestation verify oci://ghcr.io/fturleque/nexus-context-engine:0.3.0-rc.1 \
    --repo FTurleque/nexus-context-engine \
    --signer-workflow FTurleque/nexus-context-engine/.github/workflows/release.yml
```

| Résultat | Signataire | Commit source |
|---|---|---|
| réussite | `.github/workflows/release.yml@refs/tags/v0.3.0-rc.1` | `39fc24eba8d20159225dac4db855b2bb951978e4` |
