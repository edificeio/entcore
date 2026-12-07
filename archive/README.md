# Archive — export, import et duplication de ressources

Le module `archive` orchestre trois flux qui reposent sur le même mécanisme afin de permettre aux utilisateurs d'exporter et d'importer leurs ressources.
Il diffuse sur l'event bus (avec `eventBus.publish`) des messages permettant à chaque application d'exporter
et/ou d'importer ses propres données dans un répertoire convenu, puis notifie archive, qui agrège les retours.

| Flux | Déclencheur | Résultat |
| --- | --- | --- |
| **Export** | utilisateur (page archive, export unitaire) ou ADMC (`/export/user`) | un zip signé `<exportId>.zip` dans le stockage, téléchargeable une fois |
| **Import** | utilisateur qui dépose un zip d'export | ressources recréées dans les applications, rapport par appli |
| **Duplication** | `POST /archive/duplicate` (bouton « Dupliquer » des applis) | export + import enchaînés côté serveur, id de la copie |

> **Déploiement clusterisé.** Si l'ENT est déployé en mode clusterisé, chaque message est traité par **toutes les instances de tous les services**, i.e. si n 
> instances de blog sont présentes sur le cluster alors les n instances traiteront les messages venant de "user.repository". Un mécanisme dans AbstractRepositoryEvents permet de ne faire 
> traiter ces messages que par une instance.

Identifiants : `exportId` = `importId` = `<timestamp>_<userId>`. Pour la duplication, l'import réutilise l'`exportId`.

---

## 1. Diagrammes de flux

### Export

```mermaid
sequenceDiagram
    autonumber
    actor U as Utilisateur
    participant AC as ArchiveController<br/>(pod A)
    participant ES as FileSystemExportService
    participant App as Appli X<br/>(RepositoryHandler, n'importe quel pod)
    participant AB as ArchiveController<br/>(pod B, n'importe lequel)
    participant ST as Stockage<br/>(S3 / FileStorage)

    U->>AC: POST /archive/export {apps, exportDocuments, ...}
    AC->>ES: bus entcore.export {action: start}
    ES->>ES: verrou userExportInProgress (export.exists si déjà présent)<br/>Mongo archives {file_id}<br/>AsyncMap userExport (état par appli)
    ES->>ES: mkdirs export-path/<exportId> (disque local pod A)
    ES-->>App: publish user.repository {action: export, exportId, path, apps, resourcesIds}
    AC-->>U: 200 {message: export.in.progress, exportId}

    Note over App: verrou cluster export_<exportId>_<app> :<br/>un seul pod de l'appli traite l'ordre
    App->>App: RepositoryEvents.exportResources()<br/>écrit path/<Dossier i18n de l'appli>/...
    App->>ST: storage.moveFsDirectory(path, path)
    App-->>AB: send entcore.export {action: exported, app, status}

    AB->>AB: onExportDone : verrou EXPORT_LOCK_<exportId><br/>userExport.stateByModule[app] = true
    alt toutes les applis ont répondu, aucune en erreur
        AB->>ST: storage.moveDirectoryToFs(path, path) (rapatrie sur pod B)
        AB->>AB: Manifest.json (versions) + signature RSA + zip
        AB->>ST: storage.writeFsFile(exportId, <exportId>.zip)
        AB->>AB: supprime le zip local, userExportInProgress = DOWNLOAD_READY
        AB-->>AB: request export.<exportId> (consumer éventuel)
        AB->>U: e-mail ou notification timeline « export prêt »
    else une appli en erreur
        AB-->>AB: publish export.<exportId> {status: error}
        AB->>ST: deleteRecursive(path)
        AB->>U: e-mail « export en échec »
    end

    U->>AC: GET /archive/export/verify/:exportId puis GET /archive/export/:exportId
    AC->>ST: storage.sendFile(exportId)
    AC->>AC: deleteExport : fichier stocké, Mongo, userExport, userExportInProgress
```

### Import

```mermaid
sequenceDiagram
    autonumber
    actor U as Utilisateur
    participant IC as ImportController<br/>(pod A)
    participant IS as DefaultImportService
    participant ST as Stockage<br/>(S3 / FileStorage)
    participant App as Appli X<br/>(RepositoryHandler, n'importe quel pod)
    participant IB as ImportController<br/>(pod B, n'importe lequel)

    U->>IC: POST /archive/import/upload (multipart zip)
    IC->>IS: uploadArchive → import-path/<importId> (disque local)<br/>Mongo archives {import_id}
    IC-->>U: 200 {importId}

    U->>IC: GET /archive/import/analyze/:importId
    IS->>IS: unzip → import-path/<importId>_unzip/<racine>/
    IS->>IS: vérifie Manifest.json, signature RSA (si clé),<br/>droits (publicConf.apps), minimum-import-version, taille, quota
    IC-->>U: 200 {importId, apps: {app: {folder, size}}, quota}

    U->>IC: POST /archive/import/:importId/launch {apps}
    IC->>IC: consumer import.<importId>
    IC->>IS: launchImport
    IS->>IS: AsyncMap userImports[importId] = {expectedImports, counter, results}
    IS->>ST: storage.moveFsDirectory(<racine>, <racine>)
    IS->>IS: supprime le zip local et le _unzip s'il est vide (S3)
    IS-->>App: publish user.repository {action: import, importId, path: <racine>, apps}

    Note over App: verrou cluster import_<importId>_<app>
    App->>ST: storage.copyDirectoryToFs(<racine>/<dossier>, idem)
    App->>App: RepositoryEvents.importResources()
    App-->>IB: send entcore.import {action: imported, app, rapport}

    IB->>IS: imported() : verrou import_<importId><br/>results[app] = rapport, counter++
    alt counter == expectedImports
        IS-->>IC: request import.<importId> {status: ok, result: {app: rapport}}
        IS->>IS: deleteArchive : userImports, Mongo, stockage,<br/>fichiers locaux s'ils existent sur ce pod
        IC-->>U: 200 {app: rapport}
    end
```

> Limite connue : `upload`, `analyze` et `launch` sont trois requêtes HTTP qui lisent le disque local. Si elles n'arrivent pas sur le même pod archive, `analyze`/`launch` échouent. Ce n'est pas encore corrigé.

### Duplication (export + import enchaînés)

```mermaid
sequenceDiagram
    autonumber
    actor U as Utilisateur
    participant DC as DuplicationController<br/>(pod A)
    participant DS as DefaultDuplicationService<br/>(DuplicationTask)
    participant App as Appli X
    participant B as Pod archive B

    U->>DC: POST /archive/duplicate {application, resourceId}
    DC->>DS: duplicateSingleResource
    DS->>DS: export (action duplicate:export)
    DS->>DS: consumers export.<id> ET import.<id> + timer duplicate-timeout + closeHandler
    App-->>B: entcore.duplicate {action: exported}
    B-->>DS: export.<id> {status}
    DS->>DS: copyArchive → import-path/duplicate/<id>, analyzeArchive, launchImport (duplicate:import)
    App-->>B: entcore.duplicate {action: imported, rapport}
    B-->>DS: import.<id> {status, result}
    DS->>DS: DuplicationReport.extractDuplicatedId(result)
    DS-->>U: 200 {message: duplicate.in.progress, duplicateId}
    DS->>DS: déplace la copie dans le dossier explorer de l'original
```

La duplication se termine **une seule fois** (succès, erreur, timeout, fermeture de la connexion). Tout échec nettoie l'export (verrou `export.exists`, Mongo, fichier stocké) et l'import. Le timeout **n'annule pas** le travail confié aux applis : la copie peut apparaître alors que l'utilisateur a reçu une erreur.

---

## 2. Points d'entrée

### HTTP

| Route | Contrôleur | Rôle |
| --- | --- | --- |
| `POST /archive/export` | `ArchiveController.export` | lance un export des applis choisies |
| `POST /archive/export/user` | `ArchiveController.exportForUser` | export complet d'un utilisateur (ADMC, MFA) |
| `GET /archive/export?application=&resourceId=` | `ArchiveController.unitaryExport` | export d'une seule ressource |
| `GET /archive/export/verify` | `ArchiveController.verifyUserExport` | export en cours pour l'utilisateur ? |
| `GET /archive/export/verify/:exportId` | `ArchiveController.verifyExport` | attend / vérifie qu'un export est prêt |
| `GET /archive/export/:exportId` | `ArchiveController.downloadExport` | télécharge le zip puis le supprime |
| `GET /archive/export/clear`, `DELETE /archive/export/clear/user/:userId` | `ArchiveController` | libère le verrou `export.exists` |
| `POST /archive/import/upload` | `ImportController.upload` | dépose le zip |
| `GET /archive/import/analyze/:importId` | `ImportController.analyze` | contenu importable, tailles, quota |
| `POST /archive/import/:importId/launch` | `ImportController.launchImport` | lance l'import, répond avec le rapport |
| `GET /archive/import/delete/:importId` | `ImportController.delete` | abandonne un import |
| `GET /archive/import/clear` | `ImportController.clear` | vide le suivi des imports |
| `POST /archive/duplicate` | `DuplicationController.duplicate` | duplique une ressource |
| `POST /archive/api/internal/purge`, `.../reprise/export`, `.../reprise/import` | `TaskController` | déclenche les tâches planifiées |

### Bus — retours des applications vers archive

| Adresse | Consumer | Actions |
| --- | --- | --- |
| `entcore.export` | `ArchiveController.export(Message)` | `start` (lancement interne), `delete`, `exported` → `FileSystemExportService.onExportDone` |
| `entcore.import` | `ImportController.export(Message)` | `imported` → `DefaultImportService.imported` |
| `entcore.duplicate` | `DuplicationController.export(Message)` | `exported`, `imported` (instances dédiées des services d'export/import) |
| `entcore.reprise` | `RepriseController` | `imported` pour la reprise |

### Bus — adresses internes

| Adresse | Émetteur → consommateur | Contenu |
| --- | --- | --- |
| `user.repository` (publish) | archive → toutes les applis | `export`, `import`, `duplicate:export`, `duplicate:import`, `reprise:import` |
| `export.<exportId>` | pod qui finalise l'export → pod qui attend (duplication, `verify`, `synchroniseReply`) | sortie de `Zip` ou `{status: error}` |
| `import.<importId>` | pod qui reçoit le dernier `imported` → pod qui attend (`launch`, duplication) | `{status, result: {app: rapport}}` |

État partagé : `AsyncMap` `userExportInProgress`, `userExport`, `userImports`, `versions` ; verrous `EXPORT_LOCK_<exportId>`, `import_<importId>` ; collection Mongo `archives` (`file_id` / `import_id`, purgée par `DeleteOldArchivesTask`).

---

## 3. À implémenter côté application

Le câblage est fourni par `org.entcore:common` : `BaseServer` enregistre un `RepositoryHandler` sur `user.repository`, qui délègue à l'implémentation de `RepositoryEvents` passée à `setRepositoryEvents(...)`. Partir de `MongoDbRepositoryEvents`, `SqlRepositoryEvents` ou `ExplorerRepositoryEvents` plutôt que de zéro.

**Identification**
- L'appli est reconnue par son `path-prefix` sans `/` (ex. `scrapbook`), comparé à la liste `apps` du message. Les `-` sont retirés côté archive (`scrap-book` → `scrapbook`).
- Pour être importable, l'appli doit figurer dans `publicConf.apps` de la conf archive (`<app>: <workflow>`) et l'utilisateur doit avoir ce workflow.
- Le dossier de l'appli dans l'archive est sa traduction i18n (clé = titre de l'appli, sans accents) ; `createExportDirectory` le calcule. Ne pas le coder en dur.

**Export — `exportResources(resourcesIds, exportDocuments, exportSharedResources, exportId, userId, groups, exportPath, locale, host, handler)`**
- Écrire uniquement sous `exportPath/<Dossier i18n>/` ; les documents liés sous `Documents/` (`exportDocumentsDependancies`).
- Respecter `resourcesIds` (null = tout l'utilisateur) et `exportSharedResources`.
- Appeler `handler` **exactement une fois**, y compris en erreur : `new ExportResourceResult(ok, cheminRéellementÉcrit)` ou `ExportResourceResult.KO`. Sans appel, l'export ne se termine jamais pour l'utilisateur (verrou `export.exists` jusqu'au `clear`). Ne pas lever d'exception hors du handler.
- Ne pas copier soi-même vers le stockage : `RepositoryHandler` fait `moveFsDirectory` du chemin renvoyé puis envoie `exported`.

**Import — `importResources(importId, userId, userLogin, userName, importPath, locale, host, forceImportAsDuplication, handler)`**
- Lire depuis `importPath` (dossier de l'appli, déjà rapatrié sur le pod par `copyDirectoryToFs`).
- `forceImportAsDuplication = true` (duplication) : toujours créer de **nouveaux** ids, jamais réutiliser ceux de l'archive.
- Appeler `handler` **exactement une fois** avec le rapport :

  ```json
  {
    "resourcesNumber": "1", "errorsNumber": "0", "duplicatesNumber": "0",
    "mainResourceName": "scrapbook",
    "resourcesIdsMap": { "scrapbook": { "<ancienId>": "<nouvelId>" } },
    "duplicatesNumberMap": { "scrapbook": "0" }
  }
  ```

  `mainResourceName` et `resourcesIdsMap[mainResourceName]` sont **obligatoires** pour la duplication : c'est là qu'archive lit l'id de la copie. En erreur, renvoyer `{"status": "error"}` (archive répond alors en erreur au lieu de rester en attente).
- Indexer les ressources créées (explorer) comme pour une création normale.

**Multi-pods**
- L'ordre est publié à **tous** les pods ; `RepositoryHandler` prend un verrou cluster (`export_<id>_<app>`, `import_<id>_<app>`) pour qu'un seul le traite. Ne pas contourner ce verrou.
- Ne garder aucun état local entre export et import : le pod qui importe n'est pas celui qui a exporté.
- Ne pas lire `getMap()` d'un `JsonObject` reçu du bus en castant les valeurs en `JsonObject` : venu d'un autre pod, il contient des `LinkedHashMap`. Utiliser `getJsonObject(...)` / `getJsonArray(...)`.

**Versions** : le `Manifest.json` reprend la version de l'appli publiée dans l'`AsyncMap` `versions`. `minimum-import-version.<app>` (conf archive) refuse les archives plus anciennes.

---

## 4. Interactions avec le stockage (S3 / FileStorage)

Le disque local (`export-path`, `import-path`, défaut `java.io.tmpdir`) sert d'espace de travail ; le **stockage** est le seul espace partagé entre pods. Les méthodes utilisées (`org.entcore.common.storage.Storage`) :

| Étape | Appel | S3 | FileStorage |
| --- | --- | --- | --- |
| Appli, fin d'export | `moveFsDirectory(path, path)` | envoie le dossier local sur S3 (même clé) puis le supprime localement | **no-op** (même chemin) : les fichiers restent sur le disque, partagé par hypothèse |
| Archive, finalisation | `moveDirectoryToFs(path, path)` | télécharge sur le pod qui finalise | no-op |
| Archive, zip prêt | `writeFsFile(exportId, <exportId>.zip)` | upload, clé = `exportId` | copie dans l'arborescence du FileStorage |
| Archive, téléchargement | `sendFile(exportId, ...)` / `fileStats` | lecture S3 | lecture disque |
| Archive, fin / purge | `removeFile(exportId)`, `deleteRecursive(path)` | suppression S3 | suppression disque |
| Duplication, récupération du zip | `writeToFileSystem([exportId], import-path/duplicate)` | télécharge vers `import-path/duplicate/<exportId>` | copie locale |
| Archive, lancement d'import | `moveFsDirectory(<racine>, <racine>)` | envoie le dézippé sur S3 puis le supprime localement | **no-op** |
| Appli, import | `copyDirectoryToFs(dossier, dossier)` | télécharge le dossier de l'appli sur son pod | no-op : lit directement le disque |
| Archive, fin d'import | `deleteArchive` → `deleteRecursive` (stockage) + suppression locale si présente | | |

Conséquences à garder en tête :
- **Avec FileStorage, le contenu dézippé ne doit pas être supprimé avant la fin de l'import** : les applis le lisent au même chemin. Seuls le zip et un `_unzip` vide sont supprimés au lancement ; le reste part à la fin (`imported`) ou par la purge.
- Les répertoires d'export et d'import ne doivent jamais coïncider : la duplication importe dans `import-path/duplicate/` pour cette raison (sinon `import-path` = `export-path` = `/tmp` fait collisionner `<exportId>`).
- `DeleteOldArchivesTask` (cron `purgeArchive`) purge les documents Mongo `archives` de plus de `deleteDelay` heures et leurs fichiers, puis, si `enablePurgeByFileAge`, tout fichier de plus de `maxFileAge` heures sous `import-path` et `export-path`. C'est le filet de sécurité pour les fichiers laissés sur un pod.

## Configuration utile

| Clé | Défaut | Rôle |
| --- | --- | --- |
| `export-path` | `java.io.tmpdir` | espace de travail local de l'export |
| `import-path` | `java.io.tmpdir` | espace de travail local de l'import (`/duplicate` pour la duplication) |
| `archive-private-key` | — | clé RSA de signature / vérification |
| `force-encryption` | `false` | refuse les archives non signées |
| `duplicate-timeout` | `50000` ms | délai max d'une duplication, à garder sous le timeout du reverse proxy |
| `publicConf.apps` | — | applis importables et workflow requis |
| `minimum-import-version` | — | version minimale importable par appli |
| `purgeArchive`, `deleteDelay`, `enablePurgeByFileAge`, `maxFileAge` | —, 24, true, 24 | purge |
