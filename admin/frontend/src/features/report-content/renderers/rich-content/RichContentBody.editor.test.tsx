import { Suspense } from 'react';

import { beforeAll, describe, expect, it, vi } from 'vitest';

import { stubMatchMedia } from '~/mocks/matchMedia';
import { render, screen } from '~/mocks/setup';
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
