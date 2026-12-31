# Pré-version `0.4.0-rc.1` immuable et essai de mise à niveau (2026-12-31)

Relevé des tâches 3.4 à 3.9 du changement OpenSpec `version-0-4-0`, lu par `gh` et `docker buildx imagetools` le 2026-12-31.

## Pré-version publiée

| Élément | Valeur |
|---|---|
| Tag | `v0.4.0-rc.1`, objet tag `9bdda087d7a73c8d428f5766afc3287c21acb373` |
| Commit de `main` | `4b39aa83515565f1a2067f5fa7eca63a488daccb` (FTurleque/nexus-context-engine#502) |
| Run `release.yml` | [52882091901](https://github.com/FTurleque/nexus-context-engine/actions/runs/52882091901), tentative 2, conclusion `success` |
| Release | [v0.4.0-rc.1](https://github.com/FTurleque/nexus-context-engine/releases/tag/v0.4.0-rc.1), publiée le 2026-12-31T03:05:33Z, `immutable` et `prerelease` à `true` |
| Image | `ghcr.io/fturleque/nexus-context-engine:0.4.0-rc.1`, digest `sha256:2da661343face0011786daeb0bdfc4b8bcffad270edb2c5c5700c06d68e480c0` |
| Dernière version | `releases/latest` rend `v0.3.1` ; l'image `latest` porte le digest de `0.3.1`, `sha256:370673414700436b0c00039229b2320fb4ceabd5d87544a332b287ec48d6f61f` |

La tentative 1 a échoué à l'étape « Publish or resume immutable version and SHA tags » : GHCR a répondu `blob unknown to registry` à l'envoi de l'image, et aucune release GitHub n'existait. La relance des jobs échoués du même run, sur le même tag, a réussi (reprise d'un échec transitoire, [release et recovery](../../developer/release-and-recovery.md)).

## Provenance

| Objet | Contrôle | Résultat |
|---|---|---|
| Release | `gh release verify v0.4.0-rc.1` | code 0 |
| Image `0.4.0-rc.1` | `gh attestation verify oci://…` | code 0 |
| ZIP Windows x64 (`sha256:0439f07825c31000639c136e43779000bc7df72d6869d3db2d4dd7542b9ca491`) | empreinte du fichier et `gh attestation verify` | identique à la release, code 0 |
| Installateur Windows | `gh api …/attestations/sha256:…` | 2 attestations enregistrées ; fichier non téléchargé, `gh attestation verify` non lancé |

Le tag d'image `sha-4b39aa83…` porte le même digest que `0.4.0-rc.1`.

## Java embarqué

L'image déclare `JAVA_VERSION=jdk-21.0.13.1+2`. Le runtime du ZIP Windows x64 répond `Temurin-21.0.13.1+2`. L'installateur n'a pas été ouvert.

## Essai de mise à niveau depuis la 0.3.1

Sous Windows, avec les deux ZIP Windows x64 publiés, sur un `NEXUS_HOME` et un projet créés pour l'essai (deux fichiers Java, une page Markdown, un YAML avec un mot de passe fictif). Aucune donnée d'usage réel.

| Étape | Résultat |
|---|---|
| 0.3.1 : enregistrement, indexation, recherche | projet `READY`, 3 fichiers, 6 résultats sur `OrderService` |
| Copie du `NEXUS_HOME` | 7 fichiers |
| rc.1 : `project list` | projet conservé, `NOT_INDEXED` |
| rc.1 : recherche avant réindexation | refusée, code 1, « n'est pas READY » |
| rc.1 : `index` puis recherche | projet `READY`, 4 fichiers (le YAML en plus), 6 résultats |
| `redaction` sur une page qui écrit « Rédaction » | 0 résultat en 0.3.1, 1 en rc.1 |
| `--explain` sur un fichier de test | « poids 0.50 appliqué à chaque contribution » |
| `context` sur le YAML | mot de passe rendu `[REDACTED]` |
| `freshness`, `symbols` | index à jour, 4 symboles |
| Retour : 0.3.1 sur la copie restaurée | projet `READY`, 6 résultats |

## Constats

- La 0.3.1 lancée sur le `NEXUS_HOME` réindexé par la rc.1, sans restauration, répond à la recherche essayée sans signaler de version différente. Cet essai ne prouve pas que ce retour sans restauration est sûr : la consigne reste de restaurer la copie.
- Sous Windows, la sortie texte de `context` montre `\u000D` à la fin des lignes d'un fragment dont le fichier n'a que des fins de ligne `LF`. La 0.3.1 fait de même.

## Non couvert

L'installateur Windows, le ZIP multiplateforme, Linux, macOS, Docker en exécution, la recherche sémantique, JDT LS et l'import MINOS.
