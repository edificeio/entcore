import { Suspense } from 'react';

import i18n from 'i18next';
import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';

import { server } from '~/mocks/server';
import { render, screen } from '~/mocks/setup';
import RichContentBody from './RichContentBody';

const css = vi.hoisted(() => ({ loaded: false }));
vi.mock('@edifice.io/bootstrap/dist/index.css', () => {
  css.loaded = true;
  return {};
});

// Records what the editor receives, and whether the blog translations were
// there when it mounted
vi.mock('@edifice.io/react/editor', () => ({
  Editor: (props: {
    content: unknown;
    mode: string;
    focus: unknown;
    extensions?: unknown[];
  }) => (
    <div
      data-testid="editor-stub"
      data-mode={props.mode}
      data-focus={String(props.focus)}
      data-extensions={String(props.extensions?.length ?? 0)}
      data-blog-i18n={String(i18n.hasLoadedNamespace('blog'))}
    >
      {JSON.stringify(props.content)}
    </div>
  ),
}));

const CONTENT = {
  type: 'doc',
  content: [
    { type: 'paragraph', content: [{ type: 'text', text: 'touloulou' }] },
  ],
};

const renderBody = (props: Partial<Parameters<typeof RichContentBody>[0]>) =>
  render(
    <Suspense fallback={null}>
      <RichContentBody content={CONTENT} {...props} />
    </Suspense>,
  );

describe('RichContentBody', () => {
  it('renders the content read-only, without moving the focus', async () => {
    renderBody({});

    const editor = await screen.findByTestId('editor-stub');
    expect(editor).toHaveTextContent('touloulou');
    expect(editor).toHaveAttribute('data-mode', 'read');
    // focus="start" (the editor default) scrolls the page to the body on load
    expect(editor).toHaveAttribute('data-focus', 'false');
    expect(screen.getByTestId('reports-content-body')).toContainElement(editor);
  });

  it('takes the scoped Edifice styles, in a fixed theme', async () => {
    renderBody({});

    const body = await screen.findByTestId('reports-content-body');
    expect(body).toHaveClass('edifice-content');
    expect(body).toHaveAttribute('data-product', 'neo');
    expect(css.loaded).toBe(true);
    // What must come neither from the admin nor from the page of Edifice
    expect(body).toHaveStyle({
      'letter-spacing': 'normal',
      'background': 'transparent',
    });
  });

  it('hands the extensions to the editor', async () => {
    renderBody({ extensions: [{}, {}] as never });

    expect(await screen.findByTestId('editor-stub')).toHaveAttribute(
      'data-extensions',
      '2',
    );
  });

  it('loads the given namespaces before mounting the editor', async () => {
    server.use(http.get('/blog/i18n', () => HttpResponse.json({})));

    renderBody({ namespaces: ['blog'] });

    // A node view reading them would otherwise suspend the editor again and
    // again, freezing the page
    expect(await screen.findByTestId('editor-stub')).toHaveAttribute(
      'data-blog-i18n',
      'true',
    );
  });
});
