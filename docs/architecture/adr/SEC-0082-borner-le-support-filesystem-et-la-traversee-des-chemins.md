---
id: SEC-0082
title: "Borner le support aux filesystems locaux qualifiés et distinguer traversée stricte et compatibilité"
domain: security
rules: true
files: ["core/src/main/java/**", "adapters/*/src/main/java/**"]
---

# Borner le support aux filesystems locaux qualifiés et distinguer traversée stricte et compatibilité

## Context

NEXUS protège ses accès par `ProjectPathGuard`, `SafeFileIO`, `NOFOLLOW_LINKS` et un `FileLock` par projet. Deux limites demeurent (issue #52) :

- Java portable n'est pas un sandbox contre un acteur local qui modifie ancêtres, hard-links ou points de montage pendant une opération. La suite capture, ouverture, revalidation ne détecte pas un ancêtre remplacé puis restauré (ABA).
- Verrous, liens et métadonnées se comportent autrement sur les systèmes de fichiers réseau.

Java 21 n'offre pas `SecureDirectoryStream`, qui permet une traversée stricte, sur tous les providers. Windows NTFS ne l'a pas.

### Critères de décision

1. Aucune garantie n'est promise sans preuve. Ce critère prime.
2. Une exposition distante exige la traversée stricte et échoue fermée sans elle.
3. Windows local reste utilisable.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([SEC-0047](../../project/history/adr/SEC-0047-borner-le-support-filesystem-aux-filesystems-locaux-qualifies.md), [SEC-0048](../../project/history/adr/SEC-0048-distinguer-traversee-stricte-et-compatibilite-filesystem.md)) :

- **Support** : tout système de fichiers montable (promesse non démontrée) ; blocage à l'exécution selon `FileStore.type()` (heuristique fragile, qui ne décrit pas les garanties d'un montage).
- **Traversée** : dépendance native (contraintes de distribution, rien de portable sur SMB) ; refus de tout provider sans `SecureDirectoryStream` (Windows local inutilisable).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

NEXUS ne supporte que les systèmes de fichiers locaux qualifiés. `SafeFileIO` utilise la traversée stricte quand elle existe, un mode de compatibilité sinon, et un mode strict peut être exigé. Ce choix aligne la promesse sur les preuves sans exclure Windows.

**Support**

| Système de fichiers | Statut |
|---|---|
| Local des runners Ubuntu et Windows (NTFS) de la qualification dédiée | supporté quand les qualifications de la version sont vertes |
| Local équivalent sur un poste utilisateur | supporté aux mêmes conditions, selon les garanties du système hôte |
| SMB/CIFS général, NFS | non supporté |
| Volumes distribués ou synchronisés à la cohérence non démontrée | non supporté |
| WSL/DrvFS et couches de virtualisation sans qualification | non supporté |
| Acteur local privilégié qui modifie l'arborescence pendant l'opération | hors garanties |

- « Non supporté » veut dire que NEXUS ne promet ni exclusion mutuelle entre processus ni confinement au-delà du système sous-jacent. L'exécution n'échoue pas forcément.
- La frontière est tenue par la documentation et la qualification, sans blocage à l'exécution.
- Étendre le support exige une qualification complète, dans une PR séparée et un environnement représentatif et reproductible. La fixture SMB 3.1.1 loopback est une preuve ciblée, pas une extension.

**Traversée**

- `SafeFileIO` utilise toujours `SecureDirectoryStream` quand le provider l'offre. Il teste la capacité réelle, sans la déduire du système.
- `NEXUS_REQUIRE_STRICT_PATH_IO=true` (propriété `nexus.requireStrictPathIo`) refuse le mode de compatibilité avant l'ouverture du fichier, après inspection du provider et des répertoires.
- Le mode de compatibilité contrôle les composants, utilise `NOFOLLOW_LINKS` et revalide les identités avant lecture. Il ne résiste pas à l'ABA. Aucune option de production ne le force ; l'accès de test est package-private et sans état global.
- Sous Windows NTFS et UNC, la compatibilité reste disponible et le mode strict refuse.
- Aucun mode ne protège contre les hard-links, la modification d'un fichier ouvert, un changement de montage ou un administrateur local. La racine enregistrée est une frontière de confiance.

**Exposition REST**

- `direct-https`, `reverse-proxy-https` et le loopback durci exigent `NEXUS_REQUIRE_PRIVATE_STORAGE=true` et `NEXUS_REQUIRE_STRICT_PATH_IO=true`. Le garde vérifie ces deux variables ; les primitives imposent leur garantie au moment de l'accès. Un provider sans traversée stricte échoue fermé, même avec un TLS valide.
- `loopback-forward` exige Docker, token, allowlist et publication loopback déclarée, sans ces deux variables. Il ne vaut pas exposition distante. NEXUS ne peut pas vérifier la publication réelle : l'opérateur en répond.

**Cohérence de publication**

`READY` atteste une génération revalidée contre le dernier scan, pas un snapshot atomique. Un fichier peut changer entre la dernière observation et `save(READY)`, et aucun watcher ne prétend fermer cette fenêtre. Une mutation détectée donne `FAILED` puis une reconstruction, et chaque lecture est revalidée et bornée. Une cohérence instantanée exige un snapshot externe.

Périmètre : accès aux fichiers du cœur et garde d'exposition REST. Hors périmètre : confidentialité d'un stockage distant.

## Do's and Don'ts

### Do

- Ne déclarer supportés que les systèmes de fichiers locaux dont les qualifications sont vertes.
- Qualifier complètement, dans une PR séparée, avant toute extension.
- Tenir cette frontière par la documentation et la qualification.
- Utiliser `SecureDirectoryStream` chaque fois qu'il est disponible.
- Refuser le mode de compatibilité avant l'ouverture quand le mode strict est exigé.
- Garder dans ce mode contrôle des composants, `NOFOLLOW_LINKS` et revalidation des identités.
- Exiger stockage privé et traversée stricte pour toute exposition REST durcie, et échouer fermé.
- Exiger Docker, token, allowlist et publication loopback déclarée en `loopback-forward`.

### Don't

- Ne pas bloquer à l'exécution selon `FileStore.type()`.
- Ne pas présenter comme supporté un système de fichiers du tableau qui ne l'est pas.
- Ne pas élargir le contrat sur une qualification ciblée ou observationnelle.
- Ne pas promettre, sur un système non supporté, d'exclusion mutuelle ni de confinement au-delà du système sous-jacent.
- Ne pas offrir d'option de production qui force la compatibilité, ni rendre public l'accès de test.
- Ne pas présenter la compatibilité comme résistante à l'ABA.
- Ne pas publier Docker à distance en `loopback-forward`.

## Consequences

### Positive

- Le support est précis et vérifiable.
- L'exposition distante impose la traversée stricte, et Windows local fonctionne par défaut.
- SMB ou NFS peuvent être qualifiés plus tard sans changer la politique.

### Negative

- Les partages réseau restent hors support.
- Windows NTFS et UNC ne peuvent pas servir une exposition REST durcie.
- La compatibilité ne résiste pas à l'ABA et rien ne protège d'un administrateur local.
- Qualifier un réseau demande une infrastructure multi-client avec pannes injectées.

### Risks

- La compatibilité est forcée en production : accès package-private et règle automatique.
- Une exposition HTTPS démarre sans traversée stricte : le garde refuse le démarrage sans les deux variables et `SafeFileIO` refuse l'accès si le provider n'a pas cette capacité.
- Un partage réseau est pris pour supporté : matrice de support documentée.

### Réversibilité

Le support s'étend par qualification, sans changer le code de base ; le réduire touche les installations concernées. Réexaminer la décision si un besoin réel exige SMB, NFS ou un système distribué, si une infrastructure reproductible permet de les qualifier avec pannes, si Java ou le système offre des primitives plus fortes et portables ou si un incident contredit la documentation.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.rules.ts` : `no-runtime-filesystem-type-gate`, `safe-file-io-fallback-not-forceable`, `hardened-rest-requires-private-storage-and-strict-traversal`.
- Workflow `filesystem-semantics-qualification.yml` (Ubuntu et Windows) : `ProjectIndexLockManagerTest`, `SafeFileIOTest`, `FilesystemSemanticsQualificationTest`.
- Workflow `smb-filesystem-qualification.yml` : `SmbFilesystemQualificationTest`, preuve ciblée.
- `NexusRestExposureGuardTest` : exigences des modes durcis et de `loopback-forward`.
- `scripts/release/test-final-audit-contracts.sh` : capture et revalidation des identités dans le mode de compatibilité.

### Manual Enforcement

- La revue vérifie que toute extension du support arrive par une PR de qualification séparée.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 7, déploiement](../arc42/07-vue-deploiement.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : issue #52 ; [support des systèmes de fichiers](../../developer/filesystem-support.md) ; [`SecureDirectoryStream`](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/SecureDirectoryStream.html), providers OpenJDK 21 [Windows](https://github.com/openjdk/jdk21u/blob/master/src/java.base/windows/classes/sun/nio/fs/WindowsFileSystemProvider.java) et [Unix](https://github.com/openjdk/jdk21u/blob/master/src/java.base/unix/classes/sun/nio/fs/UnixFileSystemProvider.java) ; décisions liées [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md).
- Remplace : [SEC-0047](../../project/history/adr/SEC-0047-borner-le-support-filesystem-aux-filesystems-locaux-qualifies.md), [SEC-0048](../../project/history/adr/SEC-0048-distinguer-traversee-stricte-et-compatibilite-filesystem.md) · Remplacé par : —
