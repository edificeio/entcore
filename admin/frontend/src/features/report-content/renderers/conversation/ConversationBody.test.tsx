import { Suspense } from 'react';

import i18n from 'i18next';
import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import ConversationBody from './ConversationBody';

// Records whether the conversation translations were there when the editor mounted
vi.mock('@edifice.io/react/editor', () => ({
  Editor: () => (
    <div
      data-testid="editor-stub"
      data-conversation-i18n={String(i18n.hasLoadedNamespace('conversation'))}
    />
  ),
  ConversationHistoryNodeView: vi.fn(),
  ConversationHistoryRenderer: vi.fn(),
}));

describe('ConversationBody', () => {
  it('loads the conversation translations before mounting the editor', async () => {
    render(
      <Suspense fallback={null}>
        <ConversationBody content={{ type: 'doc', content: [] }} />
      </Suspense>,
    );

    // The history toggle of the editor reads them: loading them from inside
    // the editor suspended it again and again, freezing the page
    expect(await screen.findByTestId('editor-stub')).toHaveAttribute(
      'data-conversation-i18n',
      'true',
    );
  });
});
