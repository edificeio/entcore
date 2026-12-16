# Vue d'ensemble

Module de services transverses de la plate-forme (verticle `org.entcore.infra.Starter`). Le template `infra/src/main/resources/template.j2` sert au springboard pour générer la configuration de déploiement d'entcore.

Services portés par le module :

* antivirus
* envoi de mails et gestion des rebonds (`HardBounceTask`)
* génération de PDF
* contenus embarqués (`EmbedController`)
* event store et monitoring (métriques Micrometer)
* rapports CSP

Les helpers communs (MVC, i18n, Neo4j…) ne sont pas dans ce module : ils sont fournis par `org.entcore:common` (dépôt `edifice-entcore-libs`) et `web-utils`.
