# Rendus de la « Copie du contenu » par application

L'onglet « Copie du contenu » d'un signalement affiche le contenu **tel qu'il était au moment du signalement**. `ReportContent` dessine le cadre commun à toutes les applications : l'encadré d'information, la carte avec le nom de l'application et la ligne « Copie enregistrée le … ». L'intérieur de la carte est délégué au rendu de l'application d'origine (`case.module`).

Une application sans rendu dédié est affichée **en brut** (`RawContent`, JSON indenté) : rien ne casse tant que vous n'avez pas écrit le vôtre.

Exemple complet : la Messagerie, dans [`conversation/`](./conversation).

## Ajouter le rendu de votre application

1. **Connaître la forme de la copie.** `case.body` est ce que **le backend de votre module** renvoie à la modération dans son `onCopyResource` (pour la Messagerie : `ModerationBrokerListenerImpl.java`). La modération ne le transforme pas. Partez de ce code, et vérifiez sur une vraie copie :
   ```js
   await (await fetch('/moderation/api/v1/cases/<caseId>')).json();
   ```
2. **Créer un dossier `<module>/`** à côté de ce fichier, avec :
   - `types.ts` : le type de votre `case.body` et un **garde** `is<Module>Body(value: unknown)`. Le body n'est pas typé à l'exécution : vérifiez au minimum ce que vous lisez (objets, tableaux, `type: 'doc'` pour un document tiptap) ;
   - `<Module>Content.tsx` : un composant `({ reportCase }: ContentRendererProps) => …`.
3. **L'enregistrer** dans `CONTENT_RENDERERS` (`index.ts`), sous la clé `case.module` de votre application :
   ```ts
   export const CONTENT_RENDERERS = {
     conversation: ConversationContent,
     blog: BlogContent,
   };
   ```

Le nom et l'icône de l'application dans l'en-tête viennent de `common_t(module)` et de `MODULE_ICONS` (`components/ReportCaseCard/moduleIcons.ts`) : ajoutez-y votre icône si elle manque.

## Règles

- **Une copie absente ou vide** (`null`, `{}`) est déjà gérée par le cadre (« Aucune copie du contenu n'est disponible… ») : votre rendu n'est appelé qu'avec un body non vide.
- **Toujours retomber sur le brut.** Si le garde échoue, rendez `<UnformattedContent value={reportCase.body} />` (copie brute précédée de « Le contenu n'a pas pu être mis en forme ») plutôt que rien : le modérateur doit voir ce qui a été copié. Ne rejetez que ce qui empêche le rendu principal : un champ secondaire mal formé (ex. les destinataires) se traite comme absent. Un champ absent ou vide se masque (ex. la ligne « Cc : » vide) ou a un repli explicite (ex. objet vide → « (Aucun objet) »), jamais « undefined » ni un titre vide.
- **Les copies anciennes n'ont pas les champs récents.** Un champ ajouté après coup aux métadonnées (ex. `sendingDate` de la Messagerie) manque dans les signalements déjà émis : déclarez-le optionnel, vérifiez son type à l'exécution et masquez l'élément quand il manque ou est invalide. Les dates arrivent en UTC (ISO 8601) : formatez-les avec les formateurs de `useDate()` (`formatRawDate`, `formatRawDateTime`, `formatLongDateTime`…), qui les affichent dans le fuseau du modérateur et renvoient une chaîne vide sur une date illisible. N'utilisez pas `formatDate`, déprécié.
- **Contenu riche → `RichContent`**, jamais l'`Editor` Edifice importé directement (voir ci-dessous).
- **Textes** : clés `reports.detail.content.<module>.*`, uniquement dans `admin/src/main/resources/i18n/fr.json` ; interpolation `[[nom]]`, pas `{{nom}}`.
- **`data-testid`** : `reports-content-<élément>`.
- **Titres** : le cadre n'a pas de titre ; le titre de votre contenu (objet, nom du billet…) est un `h2`.

## Contenu riche (document tiptap)

```tsx
import { RichContent } from '../rich-content';

<RichContent content={body.content} />;
```

`RichContent` règle pour vous des pièges qui ne se voient pas dans le code :

| Piège                                                                                                                                                                                                      | Ce que fait `RichContent`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| L'éditeur pèse ~550 Ko (gzip)                                                                                                                                                                              | Il est chargé à part, seulement à l'ouverture de l'onglet, avec un état de chargement annoncé aux lecteurs d'écran.                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| Le CSS Edifice (`@edifice.io/bootstrap`) restylerait toute la console MUI                                                                                                                                  | Il est chargé avec l'éditeur, mais limité au build à `.edifice-content` par `vite/plugins/scopeEdificeCss.ts` : le contenu s'affiche comme dans son application (thème `neo` pour tous), le reste de la page ne change pas. Ne l'importez jamais statiquement hors de `RichContentBody` : ses 83 Ko (gzip) passeraient dans le bundle principal. Le squelette `EditorSkeleton` d'Edifice, affiché hors de cette zone, serait invisible : il est remplacé par des squelettes MUI.                                                                                                         |
| Par défaut, l'éditeur se place au début du contenu et fait défiler la page                                                                                                                                 | `focus={false}`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Le chunk de l'éditeur peut ne pas se charger (admin redéployé pendant que la page est ouverte), un nœud peut lever une erreur                                                                              | Une protection locale affiche la copie brute à la place, sans remplacer toute la page du signalement par la page d'erreur.                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| La copie est écrite par l'auteur signalé et lue par des modérateurs ; les extensions Edifice ne filtrent les adresses qu'à la lecture du HTML, pas du JSON (une iframe `src="javascript:…"` s'exécuterait) | Les adresses (`src`, `href`) sont filtrées avant rendu, y compris imbriquées dans un attribut (ex. `links[].href` des pièces jointes) : seules `http(s)`, `mailto`, `tel`, les adresses relatives et les images `data:image/…` hors iframe restent. Le `style` des iframes est retiré. Les classes choisies par l'auteur sont retirées aussi (hors `info` et `warning` des alertes) : avec le CSS Edifice, `d-none` cacherait un texte au modérateur. Les pièces jointes insérées ne gardent que les adresses de la plateforme ; sans adresse, leur bouton de téléchargement est masqué. |
| L'admin est affiché dans une iframe : un lien sans cible (`target`) s'y ouvrirait, à la place du signalement                                                                                               | Les liens du texte et les liens internes de l'ENT s'ouvrent dans un nouvel onglet, sans accès à l'admin (`noopener`). La vue Edifice d'un lien interne ne pose pas `noopener` : il est rendu comme un lien du texte avec l'aspect de sa pastille, sans l'icône de l'application. `mailto:` et `tel:` sont laissés tels quels.                                                                                                                                                                                                                                                            |
| Un document que l'éditeur ne sait pas lire (nœud inconnu…) ne lève pas d'erreur : tiptap avertit dans la console et affiche un document **vide**                                                           | Si l'éditeur est vide alors que la copie contient du texte ou un média, la copie brute est affichée avec une explication.                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| L'éditeur Edifice charge toujours la feuille de style KaTeX depuis `cdn.jsdelivr.net` (formules)                                                                                                           | Rien : comportement de `@edifice.io/react`. À savoir si une CSP stricte est posée sur l'admin.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |

### Extensions de l'éditeur (nœuds propres à votre application)

Si votre contenu contient des nœuds que l'éditeur ne connaît pas par défaut, passez par un corps chargé à part, comme la Messagerie ([`conversation/ConversationBody.tsx`](./conversation/ConversationBody.tsx)) :

```tsx
// <module>/<Module>Body.tsx — export par défaut, pour React.lazy
const EXTENSIONS = [MyNodeView(MyRenderer)]; // créées une seule fois

export default function BlogBody({ content }: RichContentBodyComponentProps) {
  return (
    <RichContentBody
      content={content}
      extensions={EXTENSIONS}
      namespaces={['blog']}
    />
  );
}

// <module>/<Module>Content.tsx
const BlogBody = lazy(() => import('./BlogBody'));
<RichContent content={body.content} Body={BlogBody} />;
```

- `RichContent` n'accepte pas d'`extensions` : le type l'interdit, pour qu'elles ne soient déclarées que dans un fichier chargé en lazy.
- **N'importez jamais `@edifice.io/react/editor` (hors `import type`) depuis `<Module>Content.tsx`** : tout l'éditeur repasserait dans le bundle principal. Seuls les fichiers chargés en lazy peuvent l'importer. Vérifiez avec `pnpm build` : l'éditeur reste dans le chunk partagé `RichContentBody-*.js`, votre `<Module>Body-*.js` ne pèse que quelques Ko et le chunk principal `index-*.js` ne grossit pas.
- **`namespaces` : les traductions lues par vos extensions.** Les rendus de nœuds Edifice lisent souvent leurs libellés dans le namespace i18n de leur application (ex. le bouton d'historique Edifice lit `conversation`), que l'admin ne charge pas. S'ils le chargent eux-mêmes, depuis l'intérieur de l'éditeur, l'éditeur se suspend et se recrée en boucle : **la page gèle**, sans erreur. Listez ces namespaces : ils sont chargés avant le montage de l'éditeur.
- **Déclarez toutes les extensions qu'utilise l'éditeur de votre application.** Un nœud inconnu rend le document illisible : le modérateur ne verrait que la copie brute.
- **Rien de ce qui a été signalé ne doit être caché par défaut.** Un rendu qui replie du contenu dans l'application (l'historique d'une réponse dans la Messagerie, où l'éditeur range tout ce qui suit une ligne horizontale) le cacherait au modérateur. La Messagerie retire donc la vue React de l'extension (`.extend({ addNodeView: null })`) : son rendu HTML, déplié, est utilisé. Le CSS Edifice masque aussi `.conversation-history` : `RichContentBody` le force visible. Vérifiez de même, dans le navigateur, qu'aucun style Edifice ne cache vos propres nœuds.

## Médias (images, vidéos, sons, fichiers)

Le backend de l'application copie les fichiers dans le stockage de la modération et **réécrit leurs adresses** dans la copie vers `/moderation/api/v1/attachments/<caseId>/<fileId>` (voir `copyFiles` dans `ModerationBrokerListenerImpl`). Le rendu affiche ces adresses telles quelles : il n'y a rien à faire côté admin, et il ne faut pas les réécrire vers le document d'origine (le modérateur verrait le fichier actuel, plus la copie).

### Pièces jointes

`case.attachments` liste tous les fichiers copiés, avec `embedded` :

- `true` : fichier inséré dans le corps, déjà affiché par `RichContent`. Sous la copie brute de repli, ajoutez `includeEmbedded` à `<ContentAttachments>` pour le lister aussi. Limite : si c'est l'éditeur qui échoue dans `RichContent`, il n'apparaît que dans le JSON, sans bouton de téléchargement ;
- `false` : fichier ajouté à côté du corps. Affichez-les avec `<ContentAttachments reportCase={reportCase} />` ([`attachments/`](./attachments)), sous le corps **et** sous la copie brute de repli. Le composant construit les liens, et n'affiche rien s'il n'y a aucun fichier (les anciens signalements n'ont pas `attachments`).

Les deux blocs prennent le CSS Edifice : `ContentAttachments` reprend le balisage et les classes du nœud `attachments` de l'éditeur. Si une montée de version change ce balisage, reportez-le ici, sinon les deux blocs différeront.

## Tester

- **Tests unitaires** (voir `conversation/*.test.tsx`) :
  - pour la mise en page autour du corps, simulez l'éditeur avec `vi.mock('@edifice.io/react/editor', …)` et vérifiez ce qu'il reçoit ;
  - pour le corps lui-même, rendez le **vrai** éditeur : il tourne dans jsdom après `stubMatchMedia()` (`~/mocks/matchMedia`). Voir `conversation/ConversationBody.test.tsx` et `rich-content/RichContentBody.editor.test.tsx` ;
  - couvrez au moins : le rendu nominal avec le vrai éditeur (nœuds propres à votre application compris), chaque champ absent ou vide, un body mal formé → `reports-content-render-error` ;
  - si vous passez des `namespaces`, servez-les dans les mocks (`mocks/moderation/handlers.ts`, `http.get('/<namespace>/i18n', …)`).
- **Données de démo** : ajoutez une copie réaliste de votre module dans `mocks/moderation/data.ts` (y compris ses cas limites observés en recette), puis vérifiez avec `pnpm dev:mock`.
- **Sur une vraie copie** : `pnpm dev` (proxy vers la recette) et un signalement de votre module.
