import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { type Case } from '~/models';
import { ReportContent } from './ReportContent';

// The real editor needs a browser layout engine
vi.mock('@edifice.io/react/editor', () => ({
  Editor: () => <div data-testid="editor-stub" />,
  ConversationHistoryNodeView: vi.fn(),
  ConversationHistoryRenderer: vi.fn(),
}));

const buildCase = (overrides: Partial<Case> = {}): Case => ({
  id: 'case-1',
  module: 'wiki',
  type: 'page',
  path: '/wiki/page-1',
  createdAt: '2026-09-28T12:02:00.000Z',
  modifiedAt: '2026-09-28T12:02:00.000Z',
  status: 'PENDING',
  title: 'Règlement intérieur',
  authorId: 'u-001',
  authorDisplayName: 'QUILLE Jean',
  authorFirstName: 'Jean',
  authorLastName: 'QUILLE',
  references: '',
  body: { foo: 'bar' },
  reports: [],
  ...overrides,
});

describe('ReportContent', () => {
  it('shows the notice about the copy', async () => {
    render(<ReportContent reportCase={buildCase()} />);

    // Waits for the admin i18n bundle, loaded asynchronously
    expect(
      await screen.findByText('Copie du contenu au moment du signalement'),
    ).toBeVisible();
    expect(screen.getByTestId('reports-content-notice')).toHaveTextContent(
      'Copie du contenu au moment du signalement',
    );
  });

  it('presents the notice as a note, not as an urgent alert', async () => {
    render(<ReportContent reportCase={buildCase()} />);

    await screen.findByText('Copie du contenu au moment du signalement');
    expect(screen.getByRole('note')).toHaveAttribute(
      'data-testid',
      'reports-content-notice',
    );
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('shows when the copy was saved, from the case creation date', async () => {
    render(<ReportContent reportCase={buildCase()} />);

    // The time depends on the time zone the tests run in: not asserted
    expect(
      await screen.findByText(
        /^Copie enregistrée le 28\/09\/2026 à \d{2}:\d{2}$/,
      ),
    ).toHaveAttribute('data-testid', 'reports-content-saved-at');
  });

  it('falls back to the raw body for a module without renderer', async () => {
    render(<ReportContent reportCase={buildCase()} />);

    expect(await screen.findByTestId('reports-content-raw')).toHaveTextContent(
      '"foo": "bar"',
    );
  });

  it('shows the application name in the card header', async () => {
    render(<ReportContent reportCase={buildCase()} />);

    // The common i18n bundle is not mocked: the key is rendered as is
    expect(
      await screen.findByTestId('reports-content-module'),
    ).toHaveTextContent('wiki');
  });

  it.each([
    ['missing', null],
    ['empty', {}],
  ])('says that no copy is available when it is %s', async (_, body) => {
    render(<ReportContent reportCase={buildCase({ body: body as never })} />);

    expect(
      await screen.findByText(
        "Aucune copie du contenu n'est disponible pour ce signalement.",
      ),
    ).toHaveAttribute('data-testid', 'reports-content-unavailable');
    expect(screen.queryByTestId('reports-content-raw')).not.toBeInTheDocument();
  });

  it('hides the saved line when the case date is invalid', async () => {
    render(<ReportContent reportCase={buildCase({ createdAt: '' })} />);

    await screen.findByText('Copie du contenu au moment du signalement');
    expect(
      screen.queryByTestId('reports-content-saved-at'),
    ).not.toBeInTheDocument();
  });

  it('renders a conversation copy with the conversation renderer', async () => {
    render(
      <ReportContent
        reportCase={buildCase({
          module: 'conversation',
          title: 'Devoirs',
          body: {
            body: { type: 'doc', content: [] },
            metadata: { from: { id: 'u-001', displayName: 'MOREL Alex' } },
          },
        })}
      />,
    );

    expect(await screen.findByTestId('editor-stub')).toBeInTheDocument();
    expect(screen.getByTestId('reports-content-subject')).toHaveTextContent(
      'Devoirs',
    );
    expect(screen.getByTestId('reports-content-module')).toHaveTextContent(
      'conversation',
    );
  });
});
