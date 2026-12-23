/**
 * Props of an element whose content takes the Edifice styles: the class the CSS
 * is limited to (see `vite/plugins/scopeEdificeCss.ts`) and the theme.
 * The theme is fixed: every moderator gets the same rendering, whatever the
 * platform. Without import, so it can be read outside the editor chunk.
 */
export const EDIFICE_CONTENT_PROPS = {
  'className': 'edifice-content',
  'data-product': 'neo',
} as const;

/**
 * What such an element must not take from the admin (MUI) nor from the page
 * styles of Edifice. For the `sx` prop: the class is repeated to win over the
 * Edifice CSS, which comes with a lazy chunk, after the MUI styles.
 */
export const EDIFICE_CONTENT_RESET = {
  letterSpacing: 'normal',
  background: 'transparent',
} as const;
