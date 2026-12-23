// @vitest-environment node
import { createRequire } from 'node:module';

import { preprocessCSS, resolveConfig } from 'vite';
import { describe, expect, it } from 'vitest';

const EDIFICE_CSS = createRequire(import.meta.url).resolve(
  '@edifice.io/bootstrap/dist/index.css',
);

describe('vite.config', () => {
  // Without the plugin, the Edifice CSS would restyle the whole admin
  it('scopes the Edifice CSS to the reported contents', async () => {
    const config = await resolveConfig({}, 'build', 'production');
    const { code } = await preprocessCSS('h1{top:1rem}', EDIFICE_CSS, config);

    expect(code).toBe('.edifice-content h1{top:10px}');
  });
});
