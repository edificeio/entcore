import { Suspense } from 'react';

import { beforeAll, describe, expect, it, vi } from 'vitest';

import { stubMatchMedia } from '~/mocks/matchMedia';
import { render, screen } from '~/mocks/setup';
import { RichContent } from './RichContent';
import RichContentBody from './RichContentBody';

// The real Edifice editor: what the moderator actually sees
beforeAll(stubMatchMedia);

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
});
