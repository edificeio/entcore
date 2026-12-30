import { beforeEach, describe, expect, it, vi } from 'vitest';

import { mockDirectory } from '~/mocks/directory';
import { render, screen } from '~/mocks/setup';
import { type Case, type JsonObject } from '~/models';
import { ConversationContent } from './ConversationContent';
import { isConversationBody, recipientNames } from './types';

// The real editor needs a browser layout engine: only check what it is given
vi.mock('@edifice.io/react/editor', () => ({
  Editor: ({ content, focus }: { content: unknown; focus?: unknown }) => (
    <div data-testid="editor-stub" data-focus={String(focus)}>
      {JSON.stringify(content)}
    </div>
  ),
  ConversationHistoryNodeView: () => ({ extend: () => ({}) }),
}));

const TIPTAP_BODY = {
  type: 'doc',
  content: [
    { type: 'paragraph', content: [{ type: 'text', text: 'touloulou' }] },
  ],
};

const empty = { users: [], groups: [] };

const buildBody = (metadata: JsonObject = {}): JsonObject => ({
  body: TIPTAP_BODY,
  metadata: {
    from: { id: 'u-001', displayName: 'MOREL Alex' },
    // Midday UTC: the same day in every timezone of the test runners
    sendingDate: '2026-09-28T11:54:00.000Z',
    to: {
      users: [{ id: 'u-002', displayName: 'Léa Martin' }],
      groups: [{ id: 'g-1', name: 'Classe 6eA' }],
    },
    cc: empty,
    cci: empty,
    ...metadata,
  },
});

const buildCase = (body: JsonObject = buildBody()): Case => ({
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
  body,
  reports: [],
});

const renderContent = (reportCase: Case = buildCase()) =>
  render(<ConversationContent reportCase={reportCase} />);

describe('ConversationContent', () => {
  beforeEach(() => {
    mockDirectory();
  });

  it.each([
    ['a deleted sender', buildCase(buildBody()), { 'u-001': null }],
    [
      'a sender without any id',
      {
        ...buildCase(
          buildBody({ from: { id: '', displayName: 'MOREL Alex' } }),
        ),
        authorId: null,
      },
      {},
    ],
  ])(
    'keeps the copied name of %s, with the default avatar',
    async (_, reportCase, people) => {
      mockDirectory(people);
      renderContent(reportCase);

      const avatar = await screen.findByTestId('reports-content-sender-avatar');
      expect(avatar.querySelector('img')).toHaveAttribute(
        'src',
        expect.stringContaining('/no-avatar'),
      );
      expect(screen.getByTestId('reports-content-sender')).toHaveTextContent(
        /^MOREL Alex$/,
      );
      expect(screen.queryByText('Compte supprimé')).not.toBeInTheDocument();
    },
  );

  it('shows the subject, sender and recipients', async () => {
    renderContent();

    expect(
      await screen.findByText('À : Léa Martin, Classe 6eA'),
    ).toHaveAttribute('data-testid', 'reports-content-to');
    expect(
      screen.getByRole('heading', { level: 2, name: 'Re : Travail de groupe' }),
    ).toBeVisible();
    expect(await screen.findByText('MOREL Alex')).toHaveAttribute(
      'data-testid',
      'reports-content-sender',
    );
  });

  it('shows when the message was sent', async () => {
    renderContent();

    const date = await screen.findByTestId('reports-content-sending-date');
    // The time depends on the timezone of the runner
    expect(date).toHaveTextContent(/^28 septembre 2026 à \d{2}:54$/);
    expect(date).toHaveAttribute('datetime', '2026-09-28T11:54:00.000Z');
  });

  it('hides the sending date of copies made before it was recorded', async () => {
    const body = buildBody();
    delete (body.metadata as JsonObject).sendingDate;
    renderContent(buildCase(body));

    await screen.findByText('À : Léa Martin, Classe 6eA');
    expect(
      screen.queryByTestId('reports-content-sending-date'),
    ).not.toBeInTheDocument();
    expect(await screen.findByTestId('editor-stub')).toHaveTextContent(
      'touloulou',
    );
  });

  it.each([
    ['null', null],
    ['empty', ''],
    ['invalid', 'not a date'],
    ['not a string', 1_790_000_000_000],
  ])('hides the sending date when it is %s', async (_, sendingDate) => {
    renderContent(buildCase(buildBody({ sendingDate })));

    await screen.findByText('À : Léa Martin, Classe 6eA');
    expect(
      screen.queryByTestId('reports-content-sending-date'),
    ).not.toBeInTheDocument();
  });

  it('falls back to the case author when the sender has no display name', async () => {
    renderContent(
      buildCase(buildBody({ from: { id: 'u-001', displayName: null } })),
    );

    expect(await screen.findByText('argus rusard')).toHaveAttribute(
      'data-testid',
      'reports-content-sender',
    );
  });

  it('uses the case author avatar when the sender id is empty', async () => {
    // A deleted sender is copied with an empty id
    renderContent(
      buildCase(buildBody({ from: { id: '', displayName: 'MOREL Alex' } })),
    );

    const avatar = await screen.findByTestId('reports-content-sender-avatar');
    expect(avatar.querySelector('img')).toHaveAttribute(
      'src',
      expect.stringContaining('u-001'),
    );
  });

  it('names an unknown sender without avatar picture', async () => {
    renderContent({
      ...buildCase(buildBody({ from: { id: '', displayName: null } })),
      authorId: '',
      authorDisplayName: '',
    });

    expect(await screen.findByText('(Expéditeur inconnu)')).toHaveAttribute(
      'data-testid',
      'reports-content-sender',
    );
    expect(
      screen.getByTestId('reports-content-sender-avatar').querySelector('img'),
    ).not.toBeInTheDocument();
  });

  it('hides empty cc and cci lines', async () => {
    renderContent();

    await screen.findByText('À : Léa Martin, Classe 6eA');
    expect(screen.queryByTestId('reports-content-cc')).not.toBeInTheDocument();
    expect(screen.queryByTestId('reports-content-cci')).not.toBeInTheDocument();
  });

  it('shows the cc line when there are cc recipients', async () => {
    renderContent(
      buildCase(
        buildBody({
          cc: { users: [{ id: 'u-3', displayName: 'Hugo Bernard' }] },
        }),
      ),
    );

    expect(await screen.findByText('Cc : Hugo Bernard')).toHaveAttribute(
      'data-testid',
      'reports-content-cc',
    );
  });

  it('ignores a group without name', async () => {
    renderContent(buildCase(buildBody({ to: { groups: [{ id: 'g' }] } })));

    await screen.findByTestId('reports-content-sender');
    expect(screen.queryByTestId('reports-content-to')).not.toBeInTheDocument();
  });

  it('renders the message body with the editor', async () => {
    renderContent();

    expect(await screen.findByTestId('editor-stub')).toHaveTextContent(
      'touloulou',
    );
  });

  it('names a message without subject', async () => {
    renderContent({ ...buildCase(), title: '' });

    expect(
      await screen.findByRole('heading', { level: 2, name: '(Aucun objet)' }),
    ).toBeVisible();
  });

  it('explains the raw body when the body is not a message', async () => {
    renderContent(buildCase({ foo: 1 }));

    expect(
      await screen.findByText(
        "Le contenu n'a pas pu être mis en forme. Voici la copie brute :",
      ),
    ).toHaveAttribute('data-testid', 'reports-content-render-error');
    expect(screen.getByTestId('reports-content-raw')).toHaveTextContent(
      '"foo": 1',
    );
  });

  it.each([
    ['under the message', buildBody()],
    ['under the raw copy', { foo: 1 }],
  ])('shows the attachments %s', async (_, body) => {
    renderContent({
      ...buildCase(body),
      attachments: [
        {
          id: '5973b006-1c2d-4e3f-8a9b-0c1d2e3f4a5b',
          filename: 'sortie.pdf',
          contentType: 'application/pdf',
          embedded: false,
        },
      ],
    });

    const content = await screen.findByTestId(
      'foo' in body ? 'reports-content-raw' : 'editor-stub',
    );
    const attachments = screen.getByTestId('reports-content-attachments');
    expect(attachments).toHaveTextContent('sortie.pdf');
    expect(
      content.compareDocumentPosition(attachments) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it.each([
    ['leaves out', 'under the message', buildBody(), 0],
    ['lists', 'under the raw copy', { foo: 1 }, 1],
  ])('%s the embedded attachments %s', async (_, __, body, count) => {
    renderContent({
      ...buildCase(body),
      attachments: [
        {
          id: '5973b006-1c2d-4e3f-8a9b-0c1d2e3f4a5b',
          filename: 'image.png',
          contentType: 'image/png',
          embedded: true,
        },
      ],
    });

    await screen.findByTestId(
      'foo' in body ? 'reports-content-raw' : 'editor-stub',
    );
    expect(
      screen.queryAllByRole('link', { name: 'Télécharger image.png' }),
    ).toHaveLength(count);
  });

  it('renders the body of a copy without metadata', async () => {
    renderContent(buildCase({ body: TIPTAP_BODY }));

    expect(await screen.findByTestId('editor-stub')).toHaveTextContent(
      'touloulou',
    );
    // Without sender in the copy, the case author is shown
    expect(await screen.findByText('argus rusard')).toHaveAttribute(
      'data-testid',
      'reports-content-sender',
    );
    expect(screen.queryByTestId('reports-content-to')).not.toBeInTheDocument();
  });
});

describe('isConversationBody', () => {
  it.each([
    { body: { type: 'doc' }, metadata: {} },
    // Recipients are optional: the message body is what matters
    { body: { type: 'doc' } },
    { body: { type: 'doc' }, metadata: 'oops' },
  ])('accepts %j', (value) => {
    expect(isConversationBody(value)).toBe(true);
  });

  it.each([
    null,
    {},
    { body: 'text', metadata: {} },
    // Not a tiptap document: the editor would render it empty
    { body: {}, metadata: {} },
    { body: { type: 'paragraph' }, metadata: {} },
  ])('rejects %j', (value) => {
    expect(isConversationBody(value)).toBe(false);
  });
});

describe('recipientNames', () => {
  it('lists users then groups, without empty names', () => {
    expect(
      recipientNames({
        users: [
          { id: '1', displayName: 'A' },
          { id: '2', displayName: null },
        ],
        groups: [
          { id: 'g1', displayName: 'G1' },
          { id: 'g2', name: 'G2' },
          { id: 'g3' },
        ],
      }),
    ).toEqual(['A', 'G1', 'G2']);
  });

  it('uses the group name when its display name is empty', () => {
    expect(
      recipientNames({
        groups: [{ id: 'g-1', displayName: '', name: 'Classe 6eA' }],
      }),
    ).toEqual(['Classe 6eA']);
  });

  it('ignores recipient lists that are not arrays', () => {
    expect(
      recipientNames({
        users: 'nobody',
        groups: [null, { id: 'g1', name: 'G1' }],
      } as unknown as Parameters<typeof recipientNames>[0]),
    ).toEqual(['G1']);
  });

  it('returns no name for missing recipients', () => {
    expect(recipientNames(undefined)).toEqual([]);
  });
});
