import { Suspense } from 'react';

import { beforeAll, describe, expect, it, vi } from 'vitest';

import { stubMatchMedia } from '~/mocks/matchMedia';
import { render, screen } from '~/mocks/setup';
import { RichContent } from './RichContent';
import RichContentBody from './RichContentBody';

// The real Edifice editor: what the moderator actually sees
beforeAll(stubMatchMedia);
// Not in jsdom, which has no layout: read by the editor next to a link
beforeAll(() => {
  Range.prototype.getClientRects ??= () => [] as unknown as DOMRectList;
  Range.prototype.getBoundingClientRect ??= () =>
    document.body.getBoundingClientRect();
});

const renderBody = (content: object) =>
  render(
    <Suspense fallback={null}>
      <RichContentBody content={content} />
    </Suspense>,
  );

const paragraph = (text: string) => ({
  type: 'paragraph',
  content: [{ type: 'text', text }],
});

describe('RichContentBody with the real editor', () => {
  it('renders the text of the copy', async () => {
    renderBody({ type: 'doc', content: [paragraph('touloulou')] });

    expect(await screen.findByText('touloulou')).toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-content-render-error'),
    ).not.toBeInTheDocument();
  });

  it('lets the text area shrink, so a wide table scrolls inside it', async () => {
    renderBody({ type: 'doc', content: [paragraph('touloulou')] });

    // The Edifice CSS makes it a flex item, as wide as its content by default
    const text = await screen.findByText('touloulou');
    expect(text.closest('.ProseMirror')?.parentElement).toHaveStyle({
      'min-width': '0',
    });
  });

  it('shows the raw copy when the editor cannot read it', async () => {
    // tiptap only warns and renders an empty document
    vi.spyOn(console, 'warn').mockImplementation(() => {});

    renderBody({
      type: 'doc',
      content: [paragraph('propos injurieux'), { type: 'nodeFromElsewhere' }],
    });

    expect(
      await screen.findByTestId('reports-content-render-error'),
    ).toBeInTheDocument();
    expect(screen.getByTestId('reports-content-raw')).toHaveTextContent(
      'propos injurieux',
    );
  });

  it('keeps an empty copy empty, without fallback', async () => {
    renderBody({ type: 'doc', content: [{ type: 'paragraph' }] });

    expect(await screen.findByTestId('editor-content')).toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-content-render-error'),
    ).not.toBeInTheDocument();
  });
});

describe('RichContent with the real editor', () => {
  it('keeps the frame of the Edifice attachments the admin resizes', async () => {
    render(
      <RichContent
        content={{
          type: 'doc',
          content: [
            {
              type: 'attachments',
              attrs: { links: [{ href: '/file', name: 'sujet.pdf' }] },
            },
          ],
        }}
      />,
    );

    const name = await screen.findByText('sujet.pdf');
    // Renamed by an Edifice upgrade, it would silently get the wrong padding:
    // its inline styles are in rem (see RichContentBody)
    expect(name.closest('.node-attachments [data-drag-handle]')).toBeVisible();
  });

  it('renders attachment links without their unsafe URLs', async () => {
    render(
      <RichContent
        content={{
          type: 'doc',
          content: [
            paragraph('voir pièces jointes'),
            {
              type: 'attachments',
              attrs: {
                links: [
                  {
                    href: '/moderation/api/v1/attachments/5973b006',
                    name: 'sujet.pdf',
                  },
                  { href: 'javascript:alert(document.domain)', name: 'cv.pdf' },
                ],
              },
            },
          ],
        }}
      />,
    );

    expect(await screen.findByText('voir pièces jointes')).toBeInTheDocument();
    const hrefs = Array.from(document.querySelectorAll('a')).map((a) =>
      a.getAttribute('href'),
    );
    expect(hrefs).toContain('/moderation/api/v1/attachments/5973b006');
    expect(hrefs.some((href) => /javascript:/i.test(href ?? ''))).toBe(false);
    expect(
      screen.queryByTestId('reports-content-render-error'),
    ).not.toBeInTheDocument();
  });

  it('opens the links in a new tab, not in the frame of the admin', async () => {
    render(
      <RichContent
        content={{
          type: 'doc',
          content: [
            {
              type: 'paragraph',
              content: [
                {
                  type: 'text',
                  text: 'externe',
                  marks: [
                    {
                      type: 'hyperlink',
                      attrs: { href: 'https://www.example.org', target: null },
                    },
                  ],
                },
                {
                  type: 'linker',
                  attrs: {
                    'href': '/actualites/threads/207',
                    'target': null,
                    'title': 'interne',
                    'data-id': '207',
                    'data-app-prefix': 'actualites',
                  },
                },
              ],
            },
          ],
        }}
      />,
    );

    expect(
      await screen.findByRole('link', { name: 'externe' }),
    ).toHaveAttribute('target', '_blank');
    const internal = screen.getByRole('link', { name: 'interne' });
    expect(internal).toHaveAttribute('href', '/actualites/threads/207');
    expect(internal).toHaveAttribute('target', '_blank');
    expect(internal).toHaveAttribute('rel', 'noopener noreferrer');
    // Still the chip of the messaging app
    expect(internal).toHaveClass('badge', 'badge-linker');
  });

  it.each([
    ['a paragraph', 'paragraph', {}],
    ['an alert', 'alert', { class: 'info' }],
  ])(
    'shows an internal link to another site in %s, without fallback',
    async (_, type, attrs) => {
      render(
        <RichContent
          content={{
            type: 'doc',
            content: [
              {
                type,
                attrs,
                content: [
                  {
                    type: 'linker',
                    attrs: {
                      'href': 'https://www.example.org/a',
                      'title': 'ailleurs',
                      'data-id': '1',
                      'data-app-prefix': 'blog',
                    },
                  },
                ],
              },
            ],
          }}
        />,
      );

      const link = await screen.findByRole('link', { name: 'ailleurs' });
      expect(link).toHaveAttribute('rel', 'noopener noreferrer');
      expect(link).toHaveAttribute('target', '_blank');
      expect(
        screen.queryByTestId('reports-content-render-error'),
      ).not.toBeInTheDocument();
    },
  );

  it('hides the download button of an attachment without URL', async () => {
    render(
      <RichContent
        content={{
          type: 'doc',
          content: [
            {
              type: 'attachments',
              attrs: {
                links: [
                  { href: '/file', name: 'sujet.pdf' },
                  { href: 'https://www.example.org/a', name: 'ailleurs.pdf' },
                ],
              },
            },
          ],
        }}
      />,
    );

    expect(await screen.findByText('ailleurs.pdf')).toBeVisible();
    // Its link was dropped (see sanitizeContent): the button would do nothing
    const buttons = document.querySelectorAll('.node-attachments a');
    expect(buttons).toHaveLength(2);
    expect(buttons[0]).toBeVisible();
    expect(buttons[1]).not.toBeVisible();
  });
});
