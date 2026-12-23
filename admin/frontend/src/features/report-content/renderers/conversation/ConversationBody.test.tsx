import { Suspense } from 'react';

import { afterEach, beforeAll, describe, expect, it } from 'vitest';

import { stubMatchMedia } from '~/mocks/matchMedia';
import { render, screen } from '~/mocks/setup';
import ConversationBody from './ConversationBody';

// The real Edifice editor, with the conversation history extension
beforeAll(stubMatchMedia);

const paragraph = (text: string) => ({
  type: 'paragraph',
  content: [{ type: 'text', text }],
});

const REPLY = {
  type: 'doc',
  content: [
    paragraph('Réponse'),
    // Anything after a horizontal rule ends up in the history: the
    // reported text may hide there, so the moderator sees it all
    {
      type: 'converstationHistory',
      content: [paragraph('Texte sous la ligne')],
    },
  ],
};

const renderBody = () =>
  render(
    <Suspense fallback={null}>
      <ConversationBody content={REPLY} />
    </Suspense>,
  );

let edificeCss: HTMLStyleElement | undefined;
afterEach(() => edificeCss?.remove());

describe('ConversationBody', () => {
  it('shows the quoted history unfolded, without toggle', async () => {
    renderBody();

    expect(await screen.findByText('Texte sous la ligne')).toBeVisible();
    expect(screen.getByText('Réponse')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });

  it('shows the history even though the Edifice CSS hides it', async () => {
    renderBody();
    const text = await screen.findByText('Texte sous la ligne');

    // The rule of @edifice.io/bootstrap (vitest does not load the CSS files),
    // after the MUI styles: the chunk of the editor brings it last
    edificeCss = document.createElement('style');
    edificeCss.textContent =
      '.edifice-content .conversation-history{opacity:0;height:0;overflow:hidden}';
    document.head.append(edificeCss);

    expect(text.closest('.conversation-history')).toHaveStyle({
      opacity: '1',
      height: 'auto',
      overflow: 'visible',
    });
  });

  it('sets the history apart from the reply', async () => {
    renderBody();

    const text = await screen.findByText('Texte sous la ligne');
    expect(text.closest('.conversation-history')).toHaveStyle({
      'border-left-style': 'solid',
      'padding-left': '16px',
    });
  });
});
