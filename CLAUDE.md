# entcore — bundle multi-modules (Maven + fronts mixtes)

Bundle de **15 modules Maven** déclarés à la racine (`pom.xml`) : `admin`, `app-registry`, `archive`, `audience`, `auth`, `cas`, `communication`, `conversation/backend`, `directory`, `feeder`, `infra`, `portal/backend`, `timeline`, `workspace`, `tests`. Chaque module est un **module Vert.x** packagé par Maven (parent `org.entcore:ent-core`, lui-même hérité de `io.edifice:app-parent`). Backend **Java/Vert.x (ent-core)**. Les fronts sont **hétérogènes selon le module** — il n'y a pas de convention front unique dans ce repo.

## Architecture

- **Maven multi-projet** : `pom.xml` racine + un `pom.xml` par module.
- **Module `infra`** : runtime cœur qui bootstrappe les autres.
- **Libs partagées** (dépendances versionnées avec le bundle, pas des modules du reactor) : `org.entcore:common`, `org.entcore:session`.
- **`conversation` et `portal`** ont leur backend Java sous `<module>/backend/` (déclarés dans le reactor en tant que `conversation/backend`, `portal/backend`) — structure plus récente. Les modules legacy (`admin`, `auth`, `timeline`, `archive`, `workspace`, `directory`…) gardent le Java directement sous `<module>/src/main/java/`.

## Fronts : quatre familles observées

| Famille | Outil | Où | Modules |
| --- | --- | --- | --- |
| **AngularJS legacy** | webpack + gulp (orchestré depuis la racine) | `<module>/src/main/resources/public/ts/` | `archive`, `workspace`, `directory` |
| **React** | Vite | `<module>/frontend/` | `conversation`, `portal` |
| **Double front** | AngularJS legacy **+** React, les deux zones dans le même module | les deux zones | `auth`, `timeline` |
| **Angular moderne (v14, Angular CLI) + React** | `ng` (angular.json) + gulp pour le packaging ; Vite pour la zone React | `admin/src/main/ts/` (console) + `admin/frontend/` (app de modération, embarquée dans la console) | `admin` |
| **Backend seul** | — (pas de front) | — | `app-registry`, `audience`, `cas`, `communication`, `feeder`, `infra` |

> La console `admin` n'est **ni** de l'AngularJS legacy **ni** du React : c'est de l'Angular moderne (Angular 14, généré via Angular CLI). Une quatrième famille à part entière — ne pas la traiter comme les autres modules legacy. Le module a aussi une zone React (`admin/frontend/`, onglet Signalements) : buildée **après** la console (le `clean` gulp vide `public/dist`), puis copiée dans `public/dist/moderation/` et `view/moderation.html`.
>
> Toujours **identifier la famille de front du module** avant d'y toucher.
>
> `auth` a déjà son propre [`auth/CLAUDE.md`](auth/CLAUDE.md) détaillant sa zone React (WAYF v2) et le routing legacy/React — s'y référer plutôt que dupliquer.
> `timeline`, autre module double front, n'a pas encore de CLAUDE.md imbriqué — à créer sur le modèle `double-front/` (zone React + zone AngularJS avec garde-fous) si des tâches y touchent prochainement.

## Commandes

| But | Commande |
| --- | --- |
| Build complet | `./build.sh` (options réelles : `--module=<module>` / `-m=<module>`, `--springboard=<env>` / `-s=<env>` (défaut `recette`), `--no-docker`) |
| Build d'un module | `./build.sh --module=<module>` ou `mvn clean install` dans le module |
| Installer tous les fronts | `pnpm install` à la racine (une seule fois pour tout le workspace) |
| Builder les fronts d'un module | `./build.sh -m=<module> buildFrontend` (n'installe que ce que le module construit), ou `pnpm --filter ./<module>/frontend run build` |
| Front React d'un module (`admin`, `auth`, `conversation`, `portal`, `timeline`) | `cd <module>/frontend && pnpm dev` |
| Front Angular moderne (`admin`) | `cd admin/src/main/ts && pnpm dev` (`ng serve --host 0.0.0.0`) ; `pnpm build` / `pnpm build-prod` ; `pnpm test` (`ng test`) ; `pnpm lint` |
| Front AngularJS legacy (`archive`, `workspace`, `directory`) | orchestré par `gulp` / `build.sh` à la racine (`gulpfile.js`) |

> **Un seul workspace pnpm** (`pnpm-workspace.yaml`) réunit la racine (AngularJS), `admin/src/main/ts` et les 6 fronts React (`admin/frontend`, `auth/frontend`, `conversation/frontend`, `portal/frontend`, `timeline/frontend`, `timeline/frontend-crna`), avec un seul `pnpm-lock.yaml` commité.
> - Node 24 ; pnpm 10.34.5, imposé par `packageManager` (un pnpm ≥ 9.7 bascule dessus tout seul).
> - Windows : pnpm repose sur des liens symboliques. Travailler sous WSL (Ubuntu) plutôt que dans Git Bash sur un disque monté dans Docker, où leur création peut échouer.
> - La CI installe en `--frozen-lockfile` : tout changement de dépendance se commite **avec** `pnpm-lock.yaml`.
> - `catalog:` porte les dépendances internes (`@edifice.io/*`, `entcore`, `ode-*`, `ngx-ode-*`) sur le tag de la branche d'équipe, que l'outillage de release réécrit. Au build, `pnpm run update:edifice` les passe à leur dernière publication : `--no-save` épargne les `package.json` mais **réécrit `pnpm-lock.yaml`**. Après un build local, ne pas commiter ce lockfile modifié (`git checkout -- pnpm-lock.yaml`) ; il ne se commite que pour un vrai changement de dépendance.
> - `catalog:react-fronts` fixe vite, vitest, `@vitest/*` et `@types/react(-dom)` pour les 6 fronts React. Une montée se fait dans le catalog, jamais dans un seul front : deux versions dupliquent les types et cassent le typecheck.
> - Les tests vitest des 6 fronts React tournent sur chaque PR (`.github/workflows/frontend-tests.yml`).

## Travailler dans UN module

1. Repérer le type de module dans la table ci-dessus (back seul / AngularJS legacy / React / double front / Angular moderne + React).
2. Builder **le module ciblé** (`--module=`) plutôt que tout le bundle quand c'est possible.
3. Respecter les conventions **propres au module** (et son CLAUDE.md imbriqué s'il en a un, comme `auth`).

## Pièges backend transverses

Trois comportements de `org.entcore:common` qui échouent **silencieusement** et coûtent cher à diagnostiquer. Ils ne sont propres à aucun module.

- **Requête fabriquée → `X-Forwarded-For` obligatoire.** Hors contexte HTTP (handler de bus, cron, tâche interne), on fabrique une requête avec `JsonHttpServerRequest`. Si le traitement alimente l'`EventStore` — ce que fait tout envoi de message, via l'enregistrement de transformation de contenu — `Renders.getIp()` lève un `NullPointerException` quand cet en-tête manque. Le piège n'est pas l'exception mais son moment : dans `transformMessageContent`, l'enregistrement se fait **avant** le `complete()` de la promesse, donc la future n'est jamais résolue et la chaîne se bloque **sans erreur, sans log, sans timeout**. Toujours reprendre le gabarit existant : `{"method":"POST","headers":{"X-Forwarded-For":"127.0.0.1"}}` (voir `ConversationController.send(Message)`).
- **Transformer de contenu : les getters ne sont pas symétriques.** `ContentTransformerResponse` renvoie le **format d'entrée assaini** dans `clean*` et **l'autre format converti** dans `*Content`. Une entrée HTML remplit `cleanHtml` + `jsonContent` ; une entrée JSON remplit `cleanJson` + **`htmlContent`**, et laisse `cleanHtml` **vide**. Lire `getCleanHtml()` par symétrie avec le flux des messages produit donc un HTML vide sans rien signaler. Le format d'entrée se choisit aussi par paramètre distinct : `ContentTransformerRequest(formats, version, String htmlContent, JsonObject jsonContent, extensions)`.
- **Migrations SQL : le chargeur transforme le fichier avant exécution.** `DB.java` supprime les commentaires `-- ` puis remplace retours à la ligne et tabulations par des espaces, et joue le script **en une seule ligne**. Un fichier valide sous `psql` ne l'est donc pas forcément une fois déployé — valider après cette transformation, pas seulement dans un client SQL. Les fichiers sont tracés par **nom** dans `<schema>.scripts` : un script déjà joué ne sera pas rejoué si on le modifie.
- **Pas de `GRANT` à écrire pour une nouvelle table.** Les `GRANT ... TO "apps"` des migrations anciennes sont un reliquat : le module exécute ses requêtes avec l'utilisateur qui a joué les migrations, donc propriétaire des tables. Vérifier la configuration `postgresql` de l'environnement avant d'en ajouter un « par sécurité ».

## Conventions de code backend

- **Constantes `static final` en tête de classe.** Elles se déclarent avec les autres champs, jamais au milieu du fichier au-dessus du bloc de méthodes qui les utilise — même quand elles ne servent qu'à une seule fonctionnalité. Un lecteur doit trouver l'état et les constantes d'une classe à un seul endroit. Pour marquer l'appartenance fonctionnelle, garder le préfixe dans le nom (`ABSENCE_*`) et une javadoc d'une ligne ; les séparateurs de section (`/* Message d'absence */`) restent réservés aux **méthodes**.
- **La validation de charge utile sort du contrôleur.** Les contrôleurs de ce repo sont déjà énormes (`ConversationController` ≈ 2 300 lignes) et grossissent à chaque feature. Une méthode de validation d'une charge utile — celle qui inspecte le corps de la requête et renvoie une clé d'erreur ou lève — va dans une classe dédiée du package `util/` du module (`AbsenceValidator.validatePayload(body)`), pas en méthode privée du contrôleur. Elle est sans état et sans dépendance : classe finale à constructeur privé, méthodes `static`, testable seule. Le contrôleur ne garde que le routage, les gardes d'autorisation et le rendu de la réponse.
- **Idem pour les utilitaires techniques.** Une méthode qui ne dépend d'aucun service injecté ni de la requête HTTP appartient au package `util/`, même si elle a besoin du `vertx` du contrôleur : il se passe en paramètre (`AsyncUtil.pause(vertx, millis)`). Le critère n'est pas « est-ce que ça touche un champ de la classe » mais « est-ce que ça relève du rôle du contrôleur ». Vérifier d'abord qu'un équivalent n'existe pas déjà dans `org.entcore:common` ou `fr.wseduc.webutils` — ces libs vivent hors de ce repo (`../edifice-entcore-libs`, `../web-utils`), donc si l'utilitaire n'y est pas, le créer dans le `util/` du module plutôt que d'ouvrir un chantier cross-repo.

## À faire / à éviter

- ✅ Garder les changements **circonscrits à un module**.
- ✅ Pour les zones AngularJS legacy : maintenance sans modernisation, sauf demande explicite.
- ❌ Ne pas tenter d'unifier les chaînes de build front (webpack/gulp legacy vs Vite vs Angular CLI) : ce sont trois écosystèmes distincts, assumés comme tels dans ce repo. Ils partagent seulement le workspace pnpm (install et lockfile).
- ❌ Ne pas présumer qu'un module ressemble à un autre : les fronts diffèrent fortement d'un module à l'autre (cf. table des familles).
- ❌ Ne pas confondre la console `admin` (Angular moderne) avec de l'AngularJS legacy — les réflexes/conventions ne sont pas les mêmes.
