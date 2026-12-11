import { Suspense } from 'react';

import { beforeAll, describe, expect, it } from 'vitest';

import { stubMatchMedia } from '~/mocks/matchMedia';
import { render, screen } from '~/mocks/setup';
import ConversationBody from './ConversationBody';

// The real Edifice editor, with the conversation history extension
beforeAll(stubMatchMedia);

const paragraph = (text: string) => ({
  type: 'paragraph',
  content: [{ type: 'text', text }],
});

describe('ConversationBody', () => {
  it('shows the quoted history unfolded, without toggle', async () => {
    render(
      <Suspense fallback={null}>
        <ConversationBody
          content={{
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
          }}
        />
      </Suspense>,
    );

    expect(await screen.findByText('Texte sous la ligne')).toBeVisible();
    expect(screen.getByText('Réponse')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });
});
