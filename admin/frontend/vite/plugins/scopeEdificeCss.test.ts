import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';

import postcss, { type Rule } from 'postcss';
import { describe, expect, it } from 'vitest';

import { EDIFICE_SCOPE, scopeEdificeCss } from './scopeEdificeCss.ts';

const EDIFICE_CSS = createRequire(import.meta.url).resolve(
  '@edifice.io/bootstrap/dist/index.css',
);

const process = (css: string, from = EDIFICE_CSS) =>
  postcss([scopeEdificeCss()]).process(css, { from }).root;

const run = (css: string, from?: string) => process(css, from).toString();

describe('scopeEdificeCss', () => {
  it.each([
    [
      'every selector of a list',
      'h1,.h1{font-size:3.2rem}',
      '.edifice-content h1,.edifice-content .h1{font-size:32px}',
    ],
    [
      'the variables of the root',
      ':root{--a:.8rem}',
      '.edifice-content{--a:8px}',
    ],
    ['the body', 'body{margin:0}', '.edifice-content{margin:0}'],
    [
      'a class of the body',
      'body.a .x{color:red}',
      '.edifice-content.a .x{color:red}',
    ],
    [
      'the themes, set on the scope itself',
      '[data-product=neo][data-theme=na] .x{color:red}',
      '.edifice-content[data-product=neo][data-theme=na] .x{color:red}',
    ],
    [
      'the root and the themes in a :where()',
      ':where(:root,[data-product]){--a:1rem}',
      ':where(.edifice-content){--a:10px}',
    ],
    [
      'the rules of a media query',
      '@media (min-width:768px){p{margin:1rem}}',
      '@media (min-width:768px){.edifice-content p{margin:10px}}',
    ],
    [
      'negative lengths',
      'p{margin:-.5rem 0}',
      '.edifice-content p{margin:-5px 0}',
    ],
  ])('scopes %s', (_, css, expected) => {
    expect(run(css)).toBe(expected);
  });

  it('keeps the steps of an animation', () => {
    expect(run('@keyframes k{from{top:1rem}to{top:0}}')).toBe(
      '@keyframes k{from{top:10px}to{top:0}}',
    );
  });

  it('keeps the fonts global', () => {
    const css = '@font-face{font-family:Marelle}';
    expect(run(css)).toBe(css);
  });

  it('leaves the other stylesheets alone', () => {
    const css = 'p{margin:1rem}';
    expect(run(css, '/src/other.css')).toBe(css);
  });

  it('handles the file when it is imported with a query', () => {
    expect(run('p{margin:0}', `${EDIFICE_CSS}?used`)).toBe(
      '.edifice-content p{margin:0}',
    );
  });
});

// Fails when an upgrade of the framework brings a style the plugin does not scope
describe('scopeEdificeCss on the published Edifice CSS', () => {
  const source = readFileSync(EDIFICE_CSS, 'utf8');
  const root = process(source);

  it('leaves no selector out of the scope', () => {
    const leaks: string[] = [];
    root.walkRules((rule) => {
      const parent = rule.parent as Rule['parent'] & { name?: string };
      if (parent?.name?.endsWith('keyframes')) return;
      leaks.push(
        ...rule.selectors.filter(
          (selector) =>
            !selector.replace(/^:where\(/, '').startsWith(EDIFICE_SCOPE) ||
            // Below the scope, it would match nothing: its styles would be lost
            /:root/.test(selector),
        ),
      );
    });
    expect(leaks).toEqual([]);
  });

  it('leaves no rem, sized for the root font of Edifice', () => {
    const leaks: string[] = [];
    root.walkDecls(({ prop, value }) => {
      if (/\drem\b/.test(value)) leaks.push(`${prop}: ${value}`);
    });
    expect(leaks).toEqual([]);
  });

  it('is still designed for 1rem = 10px, the base of the conversion', () => {
    expect(source).toMatch(/--edifice-root-font-size:\s*62\.5%/);
  });
});
