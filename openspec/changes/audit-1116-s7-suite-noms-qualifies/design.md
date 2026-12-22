# Design

**Profil :** court (remplacement mécanique).

## Contexte

Voir `proposal.md`.

## Décisions

- [Décision] Relevé de référence, exécuté sous Bash : `git ls-files ':(glob)adapters/*/src/main/java/**/*.java' ':(glob)core/src/main/java/**/*.java'`, puis recherche de `com.nexus.`, `java.`, `javax.` et `jakarta.` hors import, package, commentaire et chaîne. Le relevé affiche d'abord le nombre de fichiers lus, qui doit être supérieur à zéro.
- [Décision] Un nom imposé par une collision reste, avec un commentaire d'une ligne.
- [Décision] Pas d'ADR : lisibilité locale, ARCH-0075 et ARCH-0092 respectés.

## Traçabilité

| Constat | Tâche | Preuve |
|---|---|---|
| `AUD-QUA-07` | 1.1 à 1.3 | relevé et tests des adaptateurs |
