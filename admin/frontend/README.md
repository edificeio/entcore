# admin — frontend React (modération)

Application React 18 + TypeScript + Vite de l'onglet Signalements de la console admin. Elle est
embarquée dans la console Angular (`../src/main/ts`) : son build est copié dans
`../src/main/resources/public/dist/moderation/` et `../src/main/resources/view/moderation.html`.

## Prérequis

Ce front fait partie du workspace pnpm d'entcore (`pnpm-workspace.yaml` à la racine du repo) :
Node 24, pnpm `10.34.5` (champ `packageManager`), un seul `pnpm-lock.yaml` à la racine. Les
versions de vite, vitest, `@vitest/*` et `@types/react(-dom)` viennent de `catalog:react-fronts`,
celles de `@edifice.io/*` de `catalog:` : elles se changent dans `pnpm-workspace.yaml`, jamais ici.

## Démarrage

```bash
pnpm install   # à la racine du repo, une fois pour tout le workspace
pnpm dev       # ici : serveur de dev Vite (port 4201)
```

Build intégré au module : `./build.sh -m=admin buildFrontend` à la racine (console Angular, puis
ce front).

## Scripts utiles

| Script        | Rôle                                  |
| ------------- | ------------------------------------- |
| `pnpm dev`    | Serveur de dev Vite                   |
| `pnpm build`  | Build de production                   |
| `pnpm lint`   | ESLint sur tout le projet             |
| `pnpm format` | Prettier `--write` sur tout le projet |
| `pnpm test`   | Tests Vitest                          |

## Serveur de dev : proxy & i18n local

La config Vite (`vite.config.ts`) s'appuie sur deux plugins maison (`vite/plugins/`) :

- **`createDevProxyConfig`** (`devProxy.ts`) — construit le proxy de dev vers la recette à partir
  d'une simple liste de `routes`. Les identifiants de session sont lus depuis un fichier `.env`
  (`VITE_RECETTE`, `VITE_ONE_SESSION_ID`, `VITE_XSRF_TOKEN`). Sans `.env`, les requêtes ciblent
  `http://localhost:8090` (backend local).
- **`serveLocalI18n`** (`serveLocalI18n.ts`) — voir ci-dessous.

### Travailler sur les traductions sans backend (`serveLocalI18n`)

Par défaut, l'app charge ses traductions depuis la recette (le namespace `admin` est servi sur
`/admin/i18n`, proxifié). Le plugin `serveLocalI18n` permet d'**intercepter cette route en
dev** et de servir un fichier `fr.json` **local** à la place, pour itérer sur les libellés sans
backend qui tourne :

```ts
// vite.config.ts
serveLocalI18n({
  route: '/admin/i18n',
  filePath: resolve(import.meta.dirname, '../src/main/resources/i18n/fr.json'),
}),
```

- Si le fichier `filePath` **existe**, il est servi tel quel sur `route` (priorité sur le proxy).
- S'il **n'existe pas**, le plugin laisse passer la requête
  (`next()`) : elle repart vers le proxy comme avant. Aucun réglage à faire.

Pour activer l'i18n local : déposer un `fr.json` au chemin pointé par `filePath` (ou adapter ce
chemin). Le plugin n'agit qu'en dev (`apply: 'serve'`).

## Tests

Lancés en CI sur chaque PR (`.github/workflows/frontend-tests.yml` à la racine). En local :
`pnpm test`.
