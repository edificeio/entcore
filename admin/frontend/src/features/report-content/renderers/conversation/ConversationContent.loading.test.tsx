import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { type Case } from '~/models';
import { ConversationContent } from './ConversationContent';

// The editor chunk never arrives: the loading state stays on screen
vi.mock('./ConversationBody', () => new Promise(() => {}));

const reportCase: Case = {
  id: 'case-1',
  module: 'conversation',
  type: 'message',
  path: '/conversation/messages/m-1',
  createdAt: '2026-09-28T12:02:00.000Z',
  modifiedAt: '2026-09-28T12:02:00.000Z',
  status: 'PENDING',
  title: 'Re : Travail de groupe',
  authorId: 'u-001',
  authorDisplayName: 'argus rusard',
  authorFirstName: 'rusard',
  authorLastName: 'argus',
  references: '',
  body: { body: { type: 'doc', content: [] }, metadata: {} },
  reports: [],
};

describe('ConversationContent while the editor loads', () => {
  it('announces that the message body is loading', async () => {
    render(<ConversationContent reportCase={reportCase} />);

    // A status region is read out from its content, not named
    expect(
      await screen.findByText('Chargement du contenu du message…'),
    ).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveAttribute(
      'data-testid',
      'reports-content-body-loading',
    );
  });
});
