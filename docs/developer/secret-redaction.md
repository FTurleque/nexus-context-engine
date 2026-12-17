# Redaction des contenus sensibles

`SensitiveContentRedactor` (politique `secret-redaction-v11`) masque les clés
privées (y compris `PGP PRIVATE KEY BLOCK`), les jetons structurés, les JWT, les
credentials URI et les affectations sensibles :

| Forme | Exemples |
|---|---|
| Jetons à préfixe | `ghp_`, `github_pat_`, `AKIA`/`ASIA`, `sk-` (`sk-proj-`, `sk-ant-`), `sk_live_`/`rk_test_`, `xoxb-` et autres `xox?-`, `AIza`, `glpat-`, `npm_` |
| En-tête HTTP | `Bearer <jeton>`, quelle que soit la clé qui le porte |
| URL | `scheme://user:motdepasse@hôte`, `scheme://<jeton de 20 caractères ou plus>@hôte` |
| Ligne de commande | `--password <valeur>`, valeur citée, ou non citée jusqu'au prochain blanc, quotes intérieures comprises, et les options dont le nom se termine par `password`, `pwd`, `token`, `secret`, `api-key`, `access-token`…, en début de nom ou après un `-` (`--db-password`, `--api-key`, `--private-key`, `-token`) ; `--password-file` et `--tokenizer` ne sont pas sensibles |
| XML | `<password>…</password>` et les éléments dont le nom se termine par `secret`, `token`, `api_key`, `client_secret`, `access_key`, `private_key`…, en début de nom ou après `.`, `-` ou `_` (`<db.password>`, `<db-password>`, `<db_password>`, `<my-token>`), avec des attributs ou un bloc CDATA, sur une ligne ; `<password_hint>`, `<mytoken>` et `<tokenizer>` ne sont pas sensibles |
| Affectations | voir ci-dessous |

`SecretAssignmentScanner` traite les affectations sans parser JSON/YAML complet :
clé ASCII simple ou composite avec séparateurs `.`, `_`, `-`, éventuellement
citée, puis `:` ou `=`, avec au plus 32 espaces/tabulations autour du séparateur.
Les composants sensibles sont `api_key`, `access_token`, `auth_token`,
`client_secret`, `secret_access_key`, `access_key`, `private_key`, `secret_key`,
`password`, `passwd`, `pwd`, `secret`, `token`, `auth`, `credentials` et
`authorization` ; les séparateurs `_` ou `-` internes sont facultatifs
(`secretKey`, `accessKey`). Un composant est comparé à un segment entier de la
clé : `tokenizer`, `author`, `oauth`, `max_tokens` ou une sous-chaîne comme
`notasecretvalue` ne constituent pas une clé sensible.

Les valeurs simples/doubles citées sont masquées en conservant les quotes,
y compris les échappements et apostrophes YAML doublées. Les scalaires non cités
(incluant nombres, booléens, `null`, valeurs courtes et vides) deviennent
`[REDACTED]`. Les espaces internes, Unicode, `:` et `#` sans espace précédent
font partie du scalaire. Virgule, `}`, `]`, point-virgule et fin de ligne le
terminent ; un `#` initial ou précédé d’espace/tabulation introduit un commentaire.
Les formes ambiguës contenant une virgule ou un crochet dans une valeur doivent
être citées. Les structures imbriquées et scalaires YAML de bloc ne sont pas
interprétés comme des scalaires multilignes.

Une quote non fermée masque la valeur jusqu’à la fin de la ligne courante.
Le scanner ne traverse jamais une ligne pour chercher sa fermeture. LF, CRLF
et CR sont conservés à l’identique. La redaction est déterministe et idempotente : redigée une seconde fois, un texte déjà redigé est rendu à l’identique, sans refus (`SensitiveContentRedactorIdempotenceTest`, qui rejoue chaque cas de la sonde en LF et en CRLF et des contenus générés).
Les noms composites sont parcourus linéairement, sans répétition regex récursive.
Une valeur dépassant 4 096 caractères (1 024 pour la partie utilisateur d’une
URL, 255 pour le corps d’un jeton à préfixe, compté après le préfixe `proj-` ou
`ant-` d’un jeton `sk-`) provoque un refus du contenu entier par `OversizedSecretException`, sans
suffixe secret ni valeur dans le message d’erreur. L’indexation exclut alors le
seul fichier concerné des index lexical et sémantique (diagnostic
`INDEX_REDACTION_LIMIT` dans le rapport) et le garde dans l’index structurel ; la
construction de contexte écarte le fragment, le skill ou l’élément concerné
(diagnostic `CONTEXT_REDACTION_LIMIT` ou exclusion publique). Le reste du projet
s’indexe et le contexte se construit avec les autres fragments.

Le refus d’un jeton à préfixe compte le corps sur la même classe de caractères
que le masquage (`\w` après `gh?_`, `github_pat_`, `sk_` et `rk_` ; lettres,
chiffres, `_` et `-` après `sk-`, `glpat-` et `xox?-`) et lit le même texte, après
remplacement des blocs de clé privée complets : un jeton collé à la ligne de fin
d’un tel bloc est masqué ou refusé comme un jeton isolé. Un jeton `sk-`, `glpat-`
ou `xox?-` précédé d’un `-` hors de ce cas (marqueur PEM d’un certificat, ligne
`-----END` sans bloc, identifiant à tirets comme `a-sk-…`) n’est ni masqué ni
refusé : l’ancrage écarte le milieu d’un identifiant à tirets.

Le test `SecretRedactionProbeTest` versionne la sonde de 35 cas de l’audit du
2026-10-17 : formats couverts, identifiants ordinaires laissés intacts, et les
deux formes hors périmètre (scalaire YAML de bloc, valeur placée sur la ligne
suivant sa clé), épinglées comme limite connue.

La protection s’applique avant indexation lexicale, embeddings, estimation et
sélection des fragments, puis à nouveau dans la projection publique
(`PublicOutputProjection`, `PublicContextPolicy`) aux frontières CLI/REST/MCP,
qui redige aussi `signature`, `qualifiedName`, `source` et `target` des symboles
et relations issus de SCIP, MINOS ou JDT. Les requêtes fournies par le client restent des données client et
ne sont pas assimilées aux diagnostics internes. Voir
[recovery V011](release-and-recovery.md#mise-à-niveau-v011--formats-de-secrets),
[recovery V018](release-and-recovery.md#mise-à-niveau-v018--borne-des-jetons-sk-)
[recovery V019](release-and-recovery.md#mise-à-niveau-v019--voisinage-et-classe-des-jetons-à-préfixe),
[recovery V020](release-and-recovery.md#mise-à-niveau-v020--noms-composés)
[recovery V021](release-and-recovery.md#mise-à-niveau-v021--marqueur-begin-incomplet)
et [recovery V022](release-and-recovery.md#mise-à-niveau-v022--end-puis-begin-sur-une-ligne)
pour l’invalidation des dérivés construits sous une politique antérieure.

## OpenSpec secret-redaction

Spec : [`openspec/specs/secret-redaction/spec.md`](../../openspec/specs/secret-redaction/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

Les références renvoient aux méthodes et aux tests ; les numéros de ligne cités le sont pour les fichiers de redaction relus le 2026-11-11.

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `POLICY_VERSION` vaut `secret-redaction-v11`. | `core/src/main/java/com/nexus/security/SensitiveContentRedactor.java:21` |
| [Existant vérifié] | Borne générale d'une valeur : `MAX_SECRET_CHARS = 4096` (redactor et scanner d'assignations). Bornes plus étroites : 1 024 pour la partie utilisateur d'une URL, et un corps de jeton à préfixe borné à 255 caractères (`OVERSIZED_TOKENS`). Pour `sk-`, `sk-proj-` et `sk-ant-`, masquage et refus comptent le même corps, après le préfixe optionnel : 255 caractères sont masqués, 256 refusés. Chaque famille bornée compte son corps sur la même classe au masquage et au refus : un jeton `xox?-`, `gh?_` ou `sk_live_` qui contient un `_` est masqué jusqu'à 255 caractères de corps et refusé à 256. | `SensitiveContentRedactor.java:32-33`, `:59-80` (`STRUCTURED_TOKENS`, un motif par famille), `:143-155` ; `SensitiveContentRedactorTest#masksSkTokenWhoseBodyHas255CharactersAfterItsPrefix`, `#refusesSkTokenWhoseBodyHas256CharactersWithoutPublishingAnyPartOfIt`, `#refusesSkTokensWhoseBodyHas256To260Characters`, `#masksShortTokenContainingAnUnderscore`, `#masksTokenWhoseBodyHas255CharactersIncludingAnUnderscore`, `#refusesTokenWhoseBodyHas256CharactersIncludingAnUnderscore` ; `SecretAssignmentScanner.java:8` |
| [Existant vérifié] | `redact` remplace d'abord les blocs de clés privées par `[REDACTED]`, puis refuse le contenu entier (`OversizedSecretException`) si une valeur de ce texte dépasse sa borne, puis masque sur ce même texte dans l'ordre : jetons à préfixe (une passe par famille, sautée quand le contenu ne contient pas son préfixe littéral), JWT, `Bearer`, option `--password`, éléments XML, assignations, puis (si le texte contient `://`) jeton et mot de passe d'URL. Un jeton collé à la ligne de fin d'un bloc a donc le même voisinage au refus et au masquage. | `SensitiveContentRedactor.java:160-186` ; `SensitiveContentRedactorTest#masksTokenGluedToAPrivateKeyBlockWhoseBodyHas255Characters`, `#refusesTokenGluedToAPrivateKeyBlockWhoseBodyHas256Characters` |
| [Existant vérifié] | `replacePrivateKeyBlocks` cherche les tirets de fin d'un marqueur `-----BEGIN ` sur sa ligne seulement, en un balayage qui s'arrête au premier CR, LF ou `-----`. Un marqueur dont la fin n'est pas sur sa ligne, ou qui ne se termine ni par `PRIVATE KEY-----` ni par `PRIVATE KEY BLOCK-----`, n'ouvre pas de clé : la recherche reprend juste après son `-----BEGIN `. `BEGIN`, `END` et le type se comparent sans tenir compte de la casse ASCII ; toute suite d'espaces, de tabulations ou d'espaces insécables (U+00A0) vaut un seul blanc après `BEGIN` ou `END` et entre les mots du type, et les blancs de tête du type sont ignorés. Un bloc ouvert se ferme au premier `-----END` qui porte le même type, à la casse et aux suites de blancs près : après ses tirets si le marqueur commence sa ligne (précédé au plus de blancs ou de tirets), à la fin de sa ligne sinon. Un `-----BEGIN ` de clé privée placé après ce `-----END` sur sa ligne arrête le bloc avant lui, tirets partagés compris (`opensPrivateKeyAt`), et ouvre le bloc suivant ; la recherche s'arrête à ce `BEGIN` ou à la fin de la ligne, sans chercher la fin de ligne d'abord. Sans marqueur `-----END`, le bloc court jusqu'à la fin du contenu. Le remplacement conserve les CR et LF du bloc. | `SensitiveContentRedactor.java:432-464`, `nextMarker`, normalisation du type et recherche de la fin `:470-652`, `closingDashesOnMarkerLine` `:658-669` ; `SensitiveContentRedactorTest#privateKeyBlockAfterAMarkerThatOpensNoKeyIsRedacted`, `#markerWhoseClosingDashesAreNotOnItsLineOpensNoKey`, `#privateKeyMarkerIsRecognizedWhateverItsCaseAndBlanks`, `#endMarkerInTheMiddleOfALineClosesTheBlockAtTheEndOfItsLine`, `#endMarkerPrecededByBlanksOnItsLineClosesTheBlock`, `#serviceAccountKeyWithEscapedNewlinesHidesOnlyItsLine`, `#privateKeyBlockAfterAnEndMarkerOnTheSameLineIsRedacted`, `#twoKeysOnOneJsonLineAreBothRedacted`, `#beginOfAnotherTypeOnTheEndLineStillHidesTheRestOfTheLine`, `#endMarkerFollowedByAnIncompleteBeginKeepsClosingAtTheEndOfItsLine`, `#generatedBlocksFollowedByAnotherBlockOnTheSameLineNeverLeakABody`, `#privateKeyBlockRenderingWithoutTheV9DefectsIsUnchanged`, `#generatedPrivateKeyMarkerContentsRenderAsV9WhenV9HasNoDefect`, `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost`, `#endThenBeginRepetitionsHaveBoundedCost` |
| [Existant vérifié] | À 4 096 caractères la valeur est masquée ; à 4 097 le contenu est refusé et le message de l'exception ne contient pas la valeur. | `SecretAssignmentScanner.java:116-137` ; `SensitiveContentRedactorTest#rejectsOversizedValuesWithoutPublishingAnySuffix` |
| [Existant vérifié] | `redactField` convertit un refus en `[REDACTED]` pour un champ court de sortie publique (signature, nom qualifié) au lieu de faire échouer la réponse. | `SensitiveContentRedactor.java:197-210` ; `PublicContextPolicy.java:55`, `:64` |
| [Existant vérifié] | À l'indexation, le fichier fautif est exclu des index lexical et sémantique, reçoit le diagnostic `INDEX_REDACTION_LIMIT` (chemin relatif et `valeur sensible dépassant la limite de redaction`, jamais la valeur) et reste analysé pour l'index structurel (la mise à jour SQLite est enregistrée avant la redaction). | `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java` (`redactedOrNull` et son appelant, qui ajoute le chemin à `excludedPaths` et le diagnostic) |
| [Existant vérifié] | Un fichier indexé puis devenu non redigeable est retiré des index lexical et sémantique (`removeStaleDocuments`) ; en reconstruction complète, il n'est simplement pas réécrit. | `IndexDocumentPublisher.removeStaleDocuments` ; `ProjectIndexingServiceTest#anOversizedSecretExcludesOnlyItsFileFromDerivedIndexes` (partie lexicale) |
| [Existant vérifié] | `LuceneSearchIndex` et `SemanticIndexingService` écartent aussi, document par document, un contenu refusé (`WARNING` sur `System.Logger`, chemin relatif). | `LuceneSearchIndex.toLuceneDocumentOrNull` ; `SemanticIndexingService.redactOnce` |
| [Existant vérifié] | Construction de contexte : le fragment refusé est écarté seul, par `BudgetedContextSelector` (exclusion `<chemin> exclu : …`), `ContextBundle`, `ContextBudgetAllocator`, `SkillContextSelector` et, à la matérialisation, `ContextFragmentFactory` (diagnostic `CONTEXT_REDACTION_LIMIT`). | `BudgetedContextSelector.java:45-50` ; `ContextBundle.java:22-28` ; `ContextBudgetAllocator.java:96-102` ; `SkillContextSelector.java:38-44` ; `ContextFragmentFactory.java:143-151` |
| [Existant vérifié] | Un index Lucene n'est « présent » que si la donnée de commit `nexus.redaction.policy` égale `POLICY_VERSION` ; sinon l'indexation force une reconstruction complète. | `LuceneSearchIndex.isPresent`, `hasCurrentRedactionPolicy` ; `ProjectIndexingService` (`!searchIndex.isPresent(projectId)` force `fullRebuild`) ; `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` |
| [Existant vérifié] | Les migrations `V011`, `V018`, `V019`, `V020`, `V021` et `V022` incrémentent `generation` de tous les projets et les repassent en `NOT_INDEXED` (`last_indexed_at = NULL`) ; le registre `projects` est conservé. | `core/src/main/resources/db/migration/V011__invalidate_secret_format_indexes.sql:6-21` ; `V018__invalidate_sk_token_bound_indexes.sql:6-15` ; `V019__invalidate_token_context_bound_indexes.sql:6-15` ; `V020__invalidate_composite_name_indexes.sql:6-15` ; `V021__invalidate_private_key_marker_indexes.sql:7-16` ; `V022__invalidate_end_begin_same_line_indexes.sql:6-15` ; `SchemaMigratorSkTokenBoundUpgradeTest`, `SchemaMigratorTokenContextBoundUpgradeTest`, `SchemaMigratorCompositeNameUpgradeTest`, `SchemaMigratorPrivateKeyMarkerUpgradeTest`, `SchemaMigratorEndBeginSameLineUpgradeTest` |
| [Existant vérifié] | Le profil sémantique est `content-v` + `CONTENT_PROFILE_VERSION` (10) + `;redactionPolicy=` + `POLICY_VERSION` + bornes d'embedding ; un changement de `POLICY_VERSION` modifie donc le profil même sans toucher `CONTENT_PROFILE_VERSION`. | `SemanticIndexingService.java:27`, `:170-175` |
| [Existant vérifié] | `SemanticIndexingService.vectorize` obtient le texte sûr de chaque document par `SearchDocument.safeContent()` (une fois par document) puis part de ce texte pour l'embedding et l'extrait. | `SemanticIndexingService.vectorize`, `redactOnce` ; `SemanticIndexingServiceTest#embedsAndExcerptsRedactedTextForEveryMarkKind` |
| [Existant vérifié] | `IndexDocumentPublisher` redige le contenu de chaque fichier une fois, par `SensitiveContentRedactor.redactMarked`, et publie un `SearchDocument` porteur d'un `RedactedText` marqué de `POLICY_VERSION`. `RedactedText` n'a aucun constructeur public ni fabrique hors du redacteur. Les sessions lexicale et sémantique réutilisent un contenu marqué à la version courante et redigent tout autre contenu (brut, ou marqué sous une autre version). | `core/src/main/java/com/nexus/security/RedactedText.java` ; `RedactedTextTest` ; `LuceneSearchIndexTest#doesNotRedactAgainContentMarkedAtTheCurrentPolicyButRedactsOtherMarks` ; `ProjectIndexingBatchingTest#publishesEveryDocumentRedactedOnceAndMarkedAtTheCurrentPolicy` |

### Vues

Vue UML séquence — Que devient un fichier dont une valeur sensible dépasse la borne pendant l'indexation, et le reste du projet ? (existant)

```mermaid
sequenceDiagram
    participant Pub as IndexDocumentPublisher
    participant Red as SensitiveContentRedactor
    participant Lex as LuceneSearchIndex
    participant Sem as SemanticIndexingService
    participant Rep as IndexingReport

    loop chaque fichier scanné à publier
        Pub->>Pub: analyzeScannedFile puis updates.add (index structurel)
        Pub->>Red: redactMarked(contenu) via redactedOrNull
        alt valeur sensible trop longue (OversizedSecretException)
            Red-->>Pub: refus du contenu entier
            Pub->>Rep: diagnostic INDEX_REDACTION_LIMIT (chemin relatif, sans valeur)
            Note over Pub: chemin ajouté à excludedPaths, aucun SearchDocument créé
        else contenu redigé
            Red-->>Pub: texte avec [REDACTED]
            Pub->>Lex: document marqué dans le lot (texte réutilisé tel quel par la session)
            Pub->>Sem: document marqué dans le lot (texte réutilisé tel quel avant embedding)
        end
    end
    Pub->>Lex: removeStaleDocuments (applyChanges avec excludedPaths)
    Pub->>Sem: removeStaleDocuments (applyChanges avec excludedPaths)
    Note over Pub,Rep: le projet reste READY, les autres fichiers restent recherchables
```

Le fichier fautif n'entre ni dans le lot lexical ni dans le lot sémantique et son éventuelle ancienne version en est retirée ; les autres fichiers sont indexés normalement. Il reste dans l'index structurel. Les sessions lexicale et sémantique ne rejouent pas la redaction sur ce texte, marqué comme redigé à la version courante ; la barrière reste en place pour tout contenu non marqué ou marqué sous une autre version, qu'elles redigent avant indexation (voir [semantic-search.md](semantic-search.md)).

Exigences : `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier`, `secret-redaction › Chaque document est redigé une fois avant l'embedding`.

Exigences ajoutées par `audit-1116-s5-frontieres-coeur-api-index` (spec en attente de fusion dans `openspec/specs/`) : `secret-redaction › La redaction est idempotente` (« Corpus de la sonde de redaction », « Contenus générés »), `› Un contenu redigé par l'indexation n'est pas redigé de nouveau par les index dérivés` (« Contenu marqué par le pipeline », « Contenu non marqué », « Contenu non marqué que la redaction refuse ») et le scénario modifié « Document redigé par le pipeline ». Les tests réels de chaque scénario sont dans la traçabilité du changement (`openspec/changes/audit-1116-s5-frontieres-coeur-api-index/design.md`, section « Traçabilité ») ; les lignes de [openspec-traceability.md](openspec-traceability.md) seront ajoutées à la synchronisation des specs, la matrice refusant une ligne sans scénario dans `openspec/specs/`.

Vue Organigramme — Dans quel ordre `redact` refuse-t-il ou masque-t-il, et que font les appelants d'un refus ? (existant)

```mermaid
flowchart TD
    A["redact(contenu)"] --> C["blocs de clés privées, y compris PGP, remplacés par [REDACTED]"]
    C --> B{"valeur au-delà de sa borne dans ce texte ?; OVERSIZED_TOKENS, OVERSIZED_VALUE, OVERSIZED_URI"}
    B -- oui --> X["OversizedSecretException; contenu entier refusé, aucun suffixe publié"]
    B -- non --> D["jetons à préfixe, JWT, Bearer"]
    D --> E["option --password, éléments XML"]
    E --> F["SecretAssignmentScanner : assignations clé et valeur"]
    F --> G{"le texte contient ://"}
    G -- oui --> H["jeton et mot de passe d'URL"]
    G -- non --> R["texte redigé"]
    H --> R
    F -. "valeur d'assignation au-delà de 4 096" .-> X
    X --> I{"appelant"}
    I -- "indexation" --> I1["fichier exclu des index lexical et sémantique; INDEX_REDACTION_LIMIT"]
    I -- "construction de contexte" --> I2["fragment, skill ou élément écarté; CONTEXT_REDACTION_LIMIT ou exclusion publique"]
    I -- "sortie publique d'un champ court" --> I3["redactField renvoie [REDACTED]"]
```

Le refus et le masquage lisent le même texte : un jeton collé à un bloc de clé privée y a le même voisinage. Le refus du contenu entier évite de publier le suffixe d'un secret trop long ; chaque appelant le transforme en exclusion locale plutôt qu'en échec global. Le test de bornes `SensitiveContentRedactorTest#boundedFormsAreRedactedAtTheBoundAndRefusedJustAbove` épingle N et N+1 pour `Bearer`, `--password`, `<password>` et la partie utilisateur d'une URL. `#unquotedOptionValueContainingAQuoteIsRedactedUpToTheNextBlank` et `#xmlValueAboveTheBoundIsRefusedEvenWhenItContainsABracket` couvrent une valeur d'option non citée qui contient une quote et une valeur XML simple qui contient `]`.

Exigences : `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier`, `secret-redaction › Les formats de secrets courants sont redigés`, `secret-redaction › Les bornes étroites de redaction refusent le contenu`, `secret-redaction › Un jeton collé à un bloc de clé privée est masqué ou refusé`, `secret-redaction › Le masquage et le refus d'un jeton comptent la même classe de caractères`.

Vue Organigramme — Un jeton de la famille `sk-` est-il masqué ou refusé ? (existant)

```mermaid
flowchart TD
    A[contenu] --> B{"OVERSIZED_TOKENS : sk-, préfixe proj- ou ant- optionnel, 256 caractères de corps"}
    B -- trouvé --> R["OversizedSecretException, aucun extrait du jeton"]
    B -- absent --> C{"motif sk- : corps de 20 à 255"}
    C -- trouvé --> M["remplacement par [REDACTED]"]
    C -- absent --> N["aucun jeton sk- reconnu"]
```

Les deux motifs comptent le corps après le même préfixe optionnel, consommé de façon possessive : la borne de refus vaut la borne de masquage plus un, et aucune longueur de corps ne laisse un jeton reconnu en clair. `SensitiveContentRedactorTest` épingle 255 (masqué) et 256 (refusé) pour `sk-`, `sk-proj-` et `sk-ant-`, puis chaque longueur de 256 à 260 pour `sk-` ; `SecretRedactionProbeTest#skTokenFormatIsRedactedAtItsBoundAndRefusedAboveIt` garde le format de la sonde à sa borne.

Exigences : `secret-redaction › Un jeton sk- est masqué ou refusé à toute longueur de corps`.

Vue Organigramme — Quand une tentative du motif JWT peut-elle être sautée sans changer le résultat ? (existant)

```mermaid
flowchart TD
    A["candidat : eyJ à la position p"] --> W{"frontière de mot avant p ?"}
    W -- non --> P["échec de p seul : reprise en p + 1, le eyJ suivant peut suivre un tiret"]
    W -- oui --> B["fin e de la suite de caractères base64url qui contient p, calculée une fois par suite"]
    B --> C{"caractère en e égal à '.' et e - p - 3 au moins 10 ?"}
    C -- non --> R["aucun eyJ de la suite ne peut réussir : reprise en e"]
    C -- oui --> L{"e - p - 3 au plus 4096 ?"}
    L -- non --> S["seul un eyJ situé à partir de e - 4099 peut réussir : reprise au plus loin entre p + 1 et e - 4099"]
    L -- oui --> D["tentative du motif JWT à la position p"]
    D -- succès --> M["remplacement par [REDACTED], reprise après la fin du jeton"]
    D -- échec --> E["les segments 2 et 3 sont les mêmes pour tout eyJ suivant de la suite : reprise en e"]
```

Tous les `eyJ` d'une même suite base64url partagent la fin de leur premier segment : `redactJwts` ne retente donc pas les débuts qui ne peuvent pas réussir, et rend exactement le texte du motif seul, y compris pour un JWT précédé d'un `-`. Un `eyJ` collé à un caractère de mot échoue seul, et le début suivant de la suite est encore essayé. L'alternative CDATA des éléments XML suit la même idée : `redactXmlSecretElements` mémorise la fin du corps CDATA (premier `]`, CR ou LF) par un pointeur qui ne recule jamais, et les ouvertures comprises dans ce corps la partagent ; l'alternative de valeur simple reste évaluée à chaque ouverture, donc `<password><![CDATA[x <password>v</password>` masque la seconde valeur. Chaque caractère est balayé un nombre borné de fois : `SensitiveContentRedactorTest#forgedRepetitionOfJwtStartsIsRedactedUnchangedInUnderOneSecond` et `#forgedRepetitionOfCdataOpeningsIsRedactedUnchangedInUnderOneSecond` redigent 1 Mo de `eyJ-` ou de `<password><![CDATA[` en moins d'une seconde ; `#jwtAndCdataRenderingMatchesTheV8Patterns` et `#generatedJwtAndCdataContentsRenderAsWithTheV8Patterns` comparent le rendu aux motifs `JWT` et `XML_SECRET_ELEMENT` appliqués par `replaceAll`.

Exigences : `secret-redaction › Une répétition forgée de débuts de JWT ou de CDATA ne bloque pas la redaction`, `secret-redaction › Un JWT reste masqué quel que soit le séparateur qui le précède`.

Les noms d'élément XML et d'option sont consommés de façon possessive, puis un lookbehind de longueur bornée vérifie qu'ils se terminent par une entrée de `SENSITIVE_NAME` précédée du début du nom ou d'un séparateur (`.`, `-` ou `_` pour XML, `-` pour une option). Une clé qui contient elle-même un séparateur (`api_key`, `private-key`) reste reconnue, et un nom de 500 000 composants est traité sans retour arrière ni récursion (`SensitiveContentRedactorTest#compositeNameOfHalfAMillionComponentsHasBoundedCost`). `#xmlElementWhoseNameEndsWithASensitiveKeyIsRedacted`, `#xmlElementWhoseNameDoesNotEndWithASensitiveKeyIsKept`, `#compositeXmlNameValueIsRedactedAtTheBoundAndRefusedJustAbove`, `#optionWhoseNameEndsWithASensitiveKeyIsRedacted` et `#optionWhoseNameDoesNotEndWithASensitiveKeyIsKept` couvrent les scénarios.

Exigences : `secret-redaction › Un élément XML au nom composé est redigé`, `secret-redaction › Une option de ligne de commande au nom composé est redigée`.

Vue Organigramme — Où s'arrête un marqueur `-----BEGIN `, et où reprend la recherche quand il n'ouvre pas une clé ? (existant)

```mermaid
flowchart TD
    A["begin : prochain -----BEGIN à partir de cursor"] --> B{"trouvé ?"}
    B -- non --> Z["copier le reste, fin"]
    B -- oui --> C["balayer depuis begin + 11 jusqu'au premier CR, LF ou -----"]
    C --> L{"----- trouvé avant CR ou LF ?"}
    L -- non --> E["copier jusqu'à begin + 11; cursor = begin + 11"]
    L -- oui --> M["markerEnd : position des -----, plus 5"]
    M --> D{"marqueur terminé par PRIVATE KEY----- ou PRIVATE KEY BLOCK----- ?"}
    D -- non --> E
    E --> A
    D -- oui --> F{"-----END type----- trouvé après markerEnd ?"}
    F -- oui --> G["bloc remplacé par [REDACTED], CR et LF conservés; cursor = fin du bloc : après les tirets d'un END en début de ligne, avant un BEGIN de clé privée de sa ligne, sinon fin de sa ligne"]
    F -- non --> H["reste du contenu remplacé par [REDACTED], CR et LF conservés"]
    G --> A
```

Un marqueur dont la fin n'est pas sur sa ligne n'ouvre pas de clé. Une ligne `-----BEGIN ` incomplète, un littéral de code comme `if (line.startsWith("-----BEGIN ")) {}` ou une ligne `-----BEGIN CERT` ne font donc ni sauter le bloc suivant ni masquer la suite du contenu, quel que soit le séparateur (LF, CRLF ou CR). Un littéral dont la ligne se termine elle-même par `PRIVATE KEY-----` ouvre en revanche une clé (voir « Écarts et limites »). La reprise juste après `-----BEGIN ` retrouve aussi un vrai marqueur collé à un marqueur d'un autre type, dont les tirets de fin ouvrent la clé (`-----BEGIN CERTIFICATE-----BEGIN RSA PRIVATE KEY-----`). Entre ce point et les tirets trouvés il n'y a aucun `-----` : la reprise ne retrouve jamais le même marqueur, et chaque zone n'est balayée qu'un nombre borné de fois. `SensitiveContentRedactorTest#privateKeyBlockAfterAMarkerThatOpensNoKeyIsRedacted` couvre les blocs RSA et PGP placés derrière un marqueur qui n'ouvre pas de clé, et `#markerWhoseClosingDashesAreNotOnItsLineOpensNoKey` la fin de marqueur cherchée sur sa ligne, en LF, CRLF et CR. `#privateKeyBlockRenderingWithoutTheV9DefectsIsUnchanged` et `#generatedPrivateKeyMarkerContentsRenderAsV9WhenV9HasNoDefect` comparent le rendu à la boucle de `secret-redaction-v9`, recopiée dans le test, sur les contenus où elle ne saute aucun marqueur et ne cherche pas la fin au-delà de la ligne. `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost` redige sans changement 1 Mo de `-----BEGIN ` suivi de LF, de `-----BEGIN CERTIFICATE-----` suivi de LF, de `-----BEGIN ` répété sans séparateur, de `-----begin` suivi d'une tabulation et de `-----BEGIN` suivi d'une espace insécable, et masque un bloc ouvert suivi de 1 Mo de lignes `-----END ` incomplètes, sous 10 s.

Les mots `BEGIN`, `END` et le type se comparent sans tenir compte de la casse ASCII, et toute suite d'espaces, de tabulations ou d'espaces insécables vaut un seul blanc : `-----begin rsa private key-----`, `-----BEGIN\tRSA PRIVATE KEY-----` ou `-----BEGIN RSA PRIVATE  KEY-----` ouvrent une clé, et la ligne de fin peut porter le type avec d'autres suites de blancs. Le type du marqueur d'ouverture est normalisé une fois ; chaque occurrence de `-----` est examinée en temps constant, sans expression régulière. `#privateKeyMarkerIsRecognizedWhateverItsCaseAndBlanks` couvre ces variantes en LF et CRLF, pour un bloc complet et un bloc tronqué.

Un `-----END` qui commence sa ligne, précédé au plus de blancs ou de tirets, ferme le bloc après ses tirets. Un `-----END` placé après d'autres caractères ferme le bloc à la fin de sa ligne : dans `AAA-----END RSA PRIVATE KEY-----SECRETBODY`, `SECRETBODY` est masqué avec le bloc, et les lignes suivantes restent visibles. Une clé de compte de service JSON écrite sur une ligne avec des `\n` échappés ne masque ainsi que sa ligne, comme un bloc écrit en concaténation de chaînes ou en commentaire (`#endMarkerInTheMiddleOfALineClosesTheBlockAtTheEndOfItsLine`, `#endMarkerPrecededByBlanksOnItsLineClosesTheBlock`, `#serviceAccountKeyWithEscapedNewlinesHidesOnlyItsLine`, `#javaConcatenatedKeyHidesUpToTheEndOfItsEndLine`, `#commentedKeyHidesUpToTheEndOfItsEndLine`). `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost` couvre aussi un type de 500 000 blancs suivi de 40 000 lignes `-----END` candidates.

Quand un `-----BEGIN ` de clé privée suit le `-----END` sur la même ligne, le bloc s'arrête avant lui et le bloc suivant est masqué à son tour : `# -----END RSA PRIVATE KEY----------BEGIN EC PRIVATE KEY-----` ouvre le second bloc, que le `END` commence sa ligne ou non, et quel que soit le nombre de tirets entre le type du `END` et `BEGIN` : les tirets qui suivent le type forment une seule suite, dont les cinq derniers peuvent être les tirets d'ouverture du marqueur suivant (`-----END X-----BEGIN Y-----`, ou six à neuf tirets entre `X` et `BEGIN`). Le texte entre le `END` et ce `BEGIN` reste dans le bloc masqué. Un `BEGIN` d'un autre type n'arrête pas le bloc : tout le reste de la ligne est masqué, un `BEGIN` incomplet aussi. La recherche s'arrête au premier `BEGIN` de clé privée ou au premier CR ou LF, sans chercher d'abord la fin de la ligne : une longue ligne de blocs successifs resterait sinon quadratique. `#privateKeyBlockAfterAnEndMarkerOnTheSameLineIsRedacted` couvre les formes en LF, CRLF et CR, `#twoKeysOnOneJsonLineAreBothRedacted` deux clés de compte de service sur une ligne, `#beginOfAnotherTypeOnTheEndLineStillHidesTheRestOfTheLine` et `#endMarkerFollowedByAnIncompleteBeginKeepsClosingAtTheEndOfItsLine` le `BEGIN` qui n'ouvre pas de clé. `#generatedBlocksFollowedByAnotherBlockOnTheSameLineNeverLeakABody` génère 20 000 contenus de un à trois blocs (types RSA, EC, `PRIVATE KEY` et PGP, préfixes de commentaire, jonctions vides, avec espace, avec texte collé, avec tirets partagés ou avec six à neuf tirets ; LF, CRLF et CR) et vérifie qu'aucun corps ne reste en clair. `#endThenBeginRepetitionsHaveBoundedCost` redige en moins de 10 s environ 1 Mo de cycles `BEGIN … END` sur une seule ligne ou à raison d'un par ligne, de `-----BEGIN CERTIFICATE ` répétés après un `END`, de tirets après un `END`, et de `-----x ` après un `END` en début de ligne.

Exigences : `secret-redaction › Un marqueur BEGIN qui n'ouvre pas une clé privée ne fait pas sauter le bloc suivant`, `secret-redaction › La fin d'un marqueur BEGIN est cherchée sur sa ligne`, `secret-redaction › Un marqueur de clé privée est reconnu quelles que soient sa casse et ses blancs`, `secret-redaction › Un marqueur END hors début de ligne ferme le bloc à la fin de sa ligne`, `secret-redaction › Un marqueur END n'avale pas le marqueur BEGIN qui le suit sur sa ligne`.

Vue Organigramme — Comment un changement de politique invalide-t-il les index dérivés ? (existant)

```mermaid
flowchart TD
    P["POLICY_VERSION = secret-redaction-v11"] --> L["Lucene : commit nexus.redaction.policy"]
    P --> S["profileId sémantique : content-v10;redactionPolicy=secret-redaction-v11;…"]
    M["migrations V011, V018, V019, V020, V021 et V022 : generation + 1, NOT_INDEXED, last_indexed_at NULL"] --> N["registre des projets conservé"]
    L --> Q{"isPresent : version du commit égale POLICY_VERSION ?"}
    Q -- non --> F["fullRebuild lexical"]
    Q -- oui --> K["index lexical réutilisable"]
    S --> T{"SemanticIndexProvenance compatible ?"}
    T -- non --> V["vecteurs reconstruits à la prochaine indexation sémantique"]
    T -- oui --> W["vecteurs réutilisables"]
```

Trois mécanismes se complètent : la dernière migration d'invalidation (`V022`) invalide les projets déjà enregistrés, la donnée de commit Lucene invalide un index d'une autre politique, et le profil sémantique rend incompatible un index d'un autre profil. Le second mécanisme est testé sur son prédicat, pas de bout en bout (écart 1).

Exigences : `secret-redaction › Un changement de politique invalide les index dérivés`.

### Écarts et limites

- [Écart] 1 — Index lexical d'une ancienne politique : le code invalide et reconstruit (`LuceneSearchIndex.isPresent`, `ProjectIndexingService`). `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` prouve qu'une donnée de commit `nexus.redaction.policy` absente ou différente de `POLICY_VERSION` est rejetée ; aucun test n'enchaîne ce rejet et la reconstruction complète dans `ProjectIndexingService`. Scénario partiellement prouvé.
- [Écart] 2 — « redigé une seule fois ». Seconde barrière retirée volontairement, pour un contenu marqué à la version courante seulement, par `audit-1116-s5-frontieres-coeur-api-index` (AUD-PRF-03, gain non encore mesuré : tâche 8.4) : `IndexDocumentPublisher` redige et marque, les sessions réutilisent. Aucun compteur d'appels n'est ajouté au redacteur (une commodité de test dans l'API de production) ; la preuve est structurelle : un test vérifie que le pipeline ne publie que des documents marqués à la version courante, et un autre qu'une session ne redige pas de nouveau un contenu marqué courant (texte forgé laissé intact), contrairement à un contenu brut ou marqué sous une autre version.
- [Écart] 3 — Profil `content-vN`. L'exigence demande d'incrémenter le profil sémantique à chaque changement de politique ; le profil inclut déjà `redactionPolicy=<POLICY_VERSION>` (`SemanticIndexingService.java:264-268`), donc il change de toute façon. L'incrément manuel de `CONTENT_PROFILE_VERSION` (règle de `.claude/rules/search-and-redaction.md`) n'est vérifié par aucun test ; seuls les contrats de documentation épinglent `secret-redaction-v11` et `content-v10` (`scripts/release/test-operational-doc-contracts.sh:253-257`).
- [Écart] 4 — Le motif « chaque modification de redaction s'accompagne d'une migration » est une règle de processus : aucun test ne détecte une évolution de `SensitiveContentRedactor` sans nouvelle migration (preuve manquante).
- Limites vérifiées : les 19 formats de la spec sont les 19 cas `auditFormat` de la sonde de 35 cas ; `SecretRedactionProbeTest#probeHasThirtyFiveCasesIncludingTheNineteenAuditFormats` affirme 35, 19 et 2 limites connues. Les valeurs `secret-redaction-v5`, `secret-redaction-v6`, `secret-redaction-v7`, `secret-redaction-v8` et `secret-redaction-v9`, `secret-redaction-v10` (scénarios de migration) et `secret-redaction-v11` (courante) correspondent à `SchemaMigratorSecretFormatUpgradeTest`, `SchemaMigratorSkTokenBoundUpgradeTest`, `SchemaMigratorTokenContextBoundUpgradeTest`, `SchemaMigratorCompositeNameUpgradeTest`, `SchemaMigratorPrivateKeyMarkerUpgradeTest`, `SchemaMigratorEndBeginSameLineUpgradeTest` et à `POLICY_VERSION`. Aucun écart sur ces trois points.
- Limite : un jeton `sk-`, `glpat-` ou `xox?-` précédé d'un `-` qui n'appartient pas à un bloc de clé privée complet (après `-----END CERTIFICATE-----`, après une ligne `-----END … PRIVATE KEY-----` sans `BEGIN`, ou dans `a-sk-…`) n'est ni masqué ni refusé, à toute longueur : le masquage et le refus partagent l'ancrage `(?<![A-Za-z0-9_-])` (`SensitiveContentRedactor.notAfterDashToken`, appelé par `dashToken` et `OVERSIZED_TOKENS`). Aucun test n'épingle ce comportement.
- Limite : un marqueur coupé sur deux lignes n'ouvre pas de clé, conséquence de la règle « fin du marqueur sur sa ligne » : concaténation Java (`"-----BEGIN RSA " +` suivie de `"PRIVATE KEY-----\n" +`), chaîne Python implicite, coupure par CRLF. Le corps reste en clair ; la politique `secret-redaction-v9` le masquait. Aucun encodeur PEM ne coupe un marqueur. Le masquer ferait aussi masquer toute la suite d'une ligne `-----BEGIN ` suivie d'une ligne `"PRIVATE KEY-----"` (scénario « Marqueur incomplet suivi plus loin d'un suffixe de clé ») : une règle bornée ne distingue pas la coupure d'un littéral de parseur de celle d'une clé réelle. `SensitiveContentRedactorTest#markerSplitAcrossTwoSourceLinesOpensNoKey` et `#splitMarkerVariantsOpenNoKey` figent ce rendu.
- Limite : une ligne qui porte à la fois `-----BEGIN ` et `PRIVATE KEY-----`, quelle que soit leur casse, ouvre une clé ; sans ligne `-----END` du même type, tout le reste du contenu est masqué. C'est le cas d'un littéral de code comme `if (l.startsWith("-----BEGIN ") && l.endsWith("PRIVATE KEY-----")) {}`, ou d'une simple mention `-----begin private key-----` dans une page de documentation. C'est un masquage en trop, jamais une fuite. `SensitiveContentRedactorTest#codeLiteralEndingWithAKeySuffixMasksTheRestOfTheContent` fige ce rendu.
- Limite : ne sont pas reconnus comme marqueurs de clé privée, et leur corps reste en clair : moins de cinq tirets, une espace avant les tirets de fin (`-----BEGIN RSA PRIVATE KEY -----`), `BEGIN` collé au type (`-----BEGINRSA PRIVATE KEY-----`), des homoglyphes (tiret demi-cadratin U+2013, `E` cyrillique U+0415), un blanc Unicode autre que l'espace, la tabulation et l'espace insécable (cadratin U+2003, espace idéographique U+3000, espace sans chasse U+200B) dans `BEGIN`, `END` ou `PRIVATE KEY`, et le format PuTTY (`PuTTY-User-Key-File-3`). `SensitiveContentRedactorTest#unrecognizedPrivateKeyMarkerFormsStayInClear` fige ces rendus.
- Limite : une option n'est sensible que si sa clé suit un `-` : `--db_password valeur` reste en clair, alors que `<db_password>` est masqué (`secret-redaction › Une option de ligne de commande au nom composé est redigée`). À l'inverse, tout nom qui se termine par une clé sensible est masqué, y compris `--no-password valeur` ou `<csrf-token>` : c'est un masquage en trop, jamais une fuite.
- Limite : un élément XML n'est reconnu que si son nom est formé de lettres, chiffres, `.`, `-` et `_` et si ses attributs tiennent en 256 caractères. `<wsse:Password>` (espace de noms), `<dbPassword>` (clé non séparée) ou un élément aux attributs plus longs restent en clair. Un corps CDATA est lu jusqu'au premier `]` : `<password><![CDATA[a]b]]></password>` reste en clair, et un corps CDATA de plus de 4 096 caractères qui contient `<` ou `]` n'est ni masqué ni refusé.
- Limite : seul le chemin lexical est couvert de bout en bout pour l'indexation d'un fichier trop long ; `ProjectIndexingServiceTest#anOversizedSecretExcludesOnlyItsFileFromDerivedIndexes` n'active pas l'index sémantique, le test sémantique `SemanticIndexingServiceTest#excludesOnlyTheDocumentWhoseSecretExceedsTheRedactionBound` reste au niveau du service.

### Propositions et questions ouvertes

- [Proposition] Écrire un test d'indexation qui part d'un index Lucene dont `nexus.redaction.policy` diffère de `POLICY_VERSION`, sur un projet `READY`, et vérifie la reconstruction complète.
- [Proposition] Écrire un test d'indexation sémantique de bout en bout (fichier de 5 000 caractères dans un projet de trois fichiers, index sémantique activé).
- [Question] « redigé une seule fois » vise-t-il `SemanticIndexingService` seul, ou l'ensemble du chemin d'indexation (trois appels de `redact` au total, dont deux volontaires) ?
- [Question] Faut-il un test d'architecture ou de contrat qui impose migration, `POLICY_VERSION` et `CONTENT_PROFILE_VERSION` ensemble ?
