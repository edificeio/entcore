# À propos d'Entcore
    
* Licence : [AGPL v3](http://www.gnu.org/licenses/agpl.txt) - Copyright Edifice
* Financeur(s) : Edifice
* Développeur(s) : Edifice
* Description : l’application entcore est un noyau d'ENT modulaire et performant.


Notes d'utilisation
====================

Ent-Core est un [ENT](https://fr.wikipedia.org/wiki/Espace_num%C3%A9rique_de_travail) minimaliste,
modulaire et versatile. Il permet d'implémenter aussi bien des ENT de premier et de second degré.

**Remarques** : _Ces notes proposent une démarche rapide de prise en main (typiquement l'installation d'une machine de développement).
Elles ne détaillent pas l'installation des composants techniques (ex : base de données)._

# Installation rapide

## Récupérer le code

Installer le [Git](http://git-scm.com/) et lancer la commande suivante dans un terminal

	git clone https://github.com/edificeio/entcore

## Prérequis

* [Git](https://git-scm.com/)
* [Docker](https://docs.docker.com/get-docker/) avec le plugin `docker compose` : le build (Maven, Java 8, Node) tourne dans les conteneurs déclarés dans `docker-compose.yml`, aucune installation locale de Java, Maven ou Node n'est nécessaire.
* Un springboard (par exemple [springboard](https://github.com/edificeio/springboard)) cloné **à côté** d'entcore : c'est lui qui génère la configuration et lance la plate-forme (Vert.x, Neo4j, MongoDB, PostgreSQL) en conteneurs.

La procédure complète, springboard compris, est décrite dans le [reference-manual](https://github.com/edificeio/reference-manual/blob/master/first-steps/install-with-docker.md).

## Compiler

Le projet est un multi-module Maven (parent `io.edifice:app-parent`), orchestré par `build.sh` :

	./build.sh -s=springboard clean install

L'option `-s=` / `--springboard=` désigne le dossier du springboard voisin (défaut : `recette`).

## Lancer

Le lancement se fait depuis le springboard (`./build.sh init generateConf run` dans le dossier du springboard), puis l'application est accessible à l'URL :

	http://localhost:8090

Le schéma Neo4j est appliqué automatiquement au démarrage à partir des scripts de `infra/src/main/resources/neo4j/`.
# Montée de version majeure

## Conversation : nouveau modèle `usermessages_v2`

La table `conversation.usermessages` est remplacée par `conversation.usermessages_v2`. Ce changement est incompatible avec les versions précédentes : il impose une montée de version majeure d'entcore.

- **Schéma** : `user_id` et `message_id` passent en `UUID`. La table porte aussi des colonnes recopiées de `messages` (`is_recipient`, `is_sender`, `msg_state`, `msg_date`), qui permettent de lister les dossiers sans lire `messages`.
- **Migration automatique** (`029-conversation-optimize-usermessage-model.sql`) : elle n'est prévue que pour les environnements locaux et les installations open source. Elle ne copie que les lignes dont les identifiants sont des UUID valides : les autres liens utilisateur–message ne sont pas repris. Elle s'exécute en une seule transaction au démarrage du module, ce qui peut être long sur un volume important.
- **Ancienne table** : `conversation.usermessages` n'est pas supprimée, mais n'est plus ni lue ni écrite.
- **Archives** : une archive de messagerie exportée avant cette version ne peut pas être réimportée.

# Développer

## Configuration

La configuration de la plate-forme n'est pas dans ce dépôt : elle est générée par le springboard (`ent-core.json`) à partir de son `conf.properties` et du template `infra/src/main/resources/template.j2`. Pour la personnaliser, modifier le `conf.properties` du springboard puis relancer `./build.sh generateConf`.

## Cycle de vie

Commandes de `build.sh`, à lancer à la racine du dépôt (plusieurs commandes peuvent s'enchaîner) :

* `clean` : `mvn clean`
* `install` : build des fronts puis `mvn clean install` (tests ignorés)
* `buildFrontend` / `buildBackend` : build des fronts seuls / du backend seul
* `watch` : recompile en continu le front AngularJS d'un module et le copie dans le springboard (`-m=<module>` obligatoire)
* `ngWatch` : serveur de développement du front `admin` (Angular) sur le port 4200
* `test` : tests unitaires Maven (`mvn test`, en local)
* `itTests` : tests d'intégration k6 de `tests/src/test/js/it/`

Options :

* `-m=<module>` / `--module=<module>` : limite le build à un module (ex. `-m=directory`)
* `-s=<springboard>` / `--springboard=<springboard>` : springboard cible (défaut `recette`)
* `--no-docker` : lance Maven en local au lieu du conteneur

## Front AngularJS legacy contre une recette (sans backend local)

Sous Windows, travailler sous WSL : pnpm repose sur des liens symboliques, que Git Bash ne crée pas toujours sur un disque monté dans Docker.

Pour les modules buildés par `gulpfile.js` (`directory`, `archive`, `workspace`...), `dev-server.js` sert le dossier `public/` du module depuis le disque et proxifie tout le reste (vues serveur, `ng-app.js`, thème, API, `/assets/version`) vers une recette, avec la session d'un utilisateur connecté.

```shell
pnpm install
cp .env.template .env        # puis dev-auth-fetcher connect (ou le skill auth-user-frontend)
pnpm run dev:directory       # ouvre http://localhost:3000/userbook/mon-compte#/edit-me
```

Autre module ou autre page : `MODULE=workspace START_PATH=/workspace/workspace pnpm run legacy:dev`. Port : variable `PORT` (défaut 3000).

- Les `.ts` sont recompilés (webpack) et les templates `public/template/` rechargés automatiquement dans le navigateur.
- Les clés de `i18n/fr.json` du module sont fusionnées par-dessus celles de la recette.
- Les vues `view-src/` restent celles déployées sur la recette : un changement local n'y apparaît pas. Une feuille de style du module qu'une vue lie mais que la recette n'a pas encore se déclare dans `LOCAL_CSS` (chemins relatifs à `public/`, séparés par des virgules) pour être injectée.
- Une session expirée se traduit par une redirection vers `/auth/login`, signalée dans la console : régénérer le `.env`.

## Débugage

Le springboard démarre Vert.x avec le débogage distant activé (`ENABLE_REMOTE_DEBUG=true`) et publie le port 5000 : il suffit d'attacher un débogueur Java distant sur `localhost:5000`.

## Tests de charge

### Description

Les tests de charge sont exécutés par le conteneur `k6`, paramétré via les variables d'environnement déclarées dans `docker-compose.yml` :

- `ROOT_URL`, URL de l'ENT à appeler
- `DURATION`, durée du test
- `VUS`, nombre d'utilisateurs concurrents
- `ADMC_LOGIN` / `ADMC_PASSWORD`, compte ADMC utilisé pour préparer les données
- `DEFAULT_PASSWORD`, mot de passe des utilisateurs créés
- `RECREATE_STRUCTURES`, `true` pour rejouer les tests sur des structures neuves
- `DATA_ROOT_PATH`, chemin absolu vers les jeux de test (ne devrait pas être changé)

Certains scénarios lisent des variables supplémentaires (`NB_USERS`, `DATA_SCHOOL_NAME`, `NB_POST`…), à passer avec `-e` au lancement.

### Ajouter un test

Ajouter un fichier js de test dans `tests/src/test/js/stresstest/scenarios/impacted-module/my-scenario.js`

### Lancement

```shell
docker compose run --rm k6 run file:///home/k6/src/stresstest/scenarios/impacted-module/my-scenario.js
```
