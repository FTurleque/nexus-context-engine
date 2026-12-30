# Design

**Profil :** court (corrections locales, sans décision d'architecture).

## Contexte

- [Existant vérifié] `StdioServerTransportProvider` du SDK MCP sort de sa boucle de lecture à la première exception de désérialisation, ferme la session et laisse le processus vivant.
- [Existant vérifié] Sous Windows, le parcours de fichiers rend une jonction sans cible par `visitFileFailed`, qui faisait échouer l'indexation et la découverte.

## Vues du changement

| Vue | Type réel | Question traitée | Exigences | Destination durable |
|---|---|---|---|---|
| Activité | organigramme | Que devient une ligne reçue par le serveur MCP ? | `mcp-stdio-framing`, les deux exigences | `docs/developer/mcp.md`, section `OpenSpec mcp-stdio-framing` |
| Autres vues | | Non applicable : ni port, ni état, ni table, ni dépendance entre packages. | | |

```mermaid
flowchart TD
    ligne[Ligne sur stdin] --> octets{"1 048 576 octets au plus ?"}
    octets -- non --> fin["Diagnostic sur stderr, fin du processus"]
    octets -- oui --> lecture{"Lue par le lecteur du SDK ?"}
    lecture -- oui --> sdk[Traitement par le SDK]
    lecture -- non --> erreur["Avertissement sur stderr, erreur JSON-RPC si l'identifiant se lit"]
    erreur --> suivante[Ligne suivante]
    sdk --> suivante
```

## Décisions

- [Décision] La trame est essayée avec la méthode et le mapper du SDK, avant lui : mêmes limites, sans remplacer le transport. Contrepartie : chaque trame est désérialisée deux fois, dans la borne d'octets.
- [Décision] L'erreur part par le transport du SDK, seul à écrire sur stdout (ARCH-0075). Ce transport interdit une réponse sans identifiant : une telle trame est seulement journalisée.
- [Décision] Le SDK retient une requête reçue avant l'initialisation, et son fil retient la JVM : un fil démon termine le processus 5 secondes après la fermeture. Contrepartie : un appel encore en cours, une indexation par exemple, est coupé comme par un arrêt du processus.
- [Décision] Le SDK n'écrit plus aucune réponse après la fin de l'entrée : elle lui est annoncée quand les réponses dues sont écrites, ou après 5 secondes.
- [Décision] Une jonction sans cible se reconnaît à trois faits : point d'analyse, répertoire, aucun répertoire au bout. Toute autre erreur reste un échec.
- [Décision] Le type d'une entrée se contrôle sans suivre les liens, juste avant l'ouverture. [Écart] Une entrée remplacée entre les deux n'est pas couverte.
- [Décision] Aucun ADR : les décisions acceptées, SEC-0082 compris, ne changent pas.

## Stratégie de vérification

Serveur réel lancé en processus, bornes à N et N+1 ; jonctions réelles par `mklink /J` sous Windows ; tube réel par `mkfifo` sous POSIX, avec un délai.

## Traçabilité

Scénarios et preuves : `docs/developer/openspec-traceability.md`.
