import type { Plugin } from 'postcss';

/** Elements inside this selector get the Edifice styles, the others none. */
export const EDIFICE_SCOPE = '.edifice-content';

/** The only stylesheet to transform. */
const EDIFICE_CSS =
  /@edifice\.io[\\/]bootstrap[\\/]dist[\\/]index\.css(?:\?.*)?$/;

/** `1rem` in the Edifice applications, whose root font size is 62.5%. */
const REM_IN_PX = 10;
const REM = /(\d*\.?\d+)rem\b/g;

/** `:root`, `html` or `body`, with the attributes, classes or :has() attached to it. */
const ROOT =
  /^(?::root|html|body)((?:\[[^\]]*\]|:has\([^)]*\)|\.[\w-]+)*)(?=$|[\s>+~])/;
/** Theme attributes, set on `<html>` by the Edifice applications. */
const THEME = /^((?:\[data-(?:product|theme|skin|bs-theme)[^\]]*\])+)/;

/** The same ones inside a `:where()`, which holds no other selector. */
const WHERE = /^:where\(([^()]*)\)/;

const isOnScope = (selector: string): boolean =>
  ROOT.test(selector) || THEME.test(selector);

const scopeSelector = (selector: string): string => {
  const where = WHERE.exec(selector)?.[1]?.split(',');
  if (where?.every((item) => isOnScope(item.trim()))) {
    return selector.replace(WHERE, `:where(${EDIFICE_SCOPE})`);
  }
  const onScope = [ROOT, THEME].find((pattern) => pattern.test(selector));
  return onScope
    ? selector.replace(onScope, `${EDIFICE_SCOPE}$1`)
    : `${EDIFICE_SCOPE} ${selector}`;
};

const remToPx = (value: string): string =>
  value.replace(
    REM,
    (_, rem: string) => `${+(Number(rem) * REM_IN_PX).toFixed(3)}px`,
  );

/**
 * Limits the Edifice CSS to `EDIFICE_SCOPE`, so a reported content looks as in
 * its application while the MUI admin around it is left untouched:
 * - every selector is prefixed; those of the page and of the theme are moved to
 *   the scope itself;
 * - `rem` lengths become `px`: the root font size is not the same in the admin.
 *
 * Fonts, `@import` and animations stay global: they style nothing by themselves.
 */
export const scopeEdificeCss = (): Plugin => ({
  postcssPlugin: 'scope-edifice-css',
  Once(root) {
    if (!EDIFICE_CSS.test(root.source?.input.file ?? '')) return;

    root.walkDecls((declaration) => {
      declaration.value = remToPx(declaration.value);
    });
    root.walkRules((rule) => {
      // The steps of an animation (`from`, `50%`…) are not selectors
      const { parent } = rule;
      if (parent?.type === 'atrule' && /keyframes$/.test(parent.name)) return;
      rule.selectors = rule.selectors.map(scopeSelector);
    });
  },
});
