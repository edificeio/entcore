import { beforeEach, describe, expect, it } from 'vitest';

import { type Case, type Report } from '~/models';
import {
  mockDirectory,
  mockDirectoryFailure,
  scrollCardsIntoView,
} from '~/mocks/directory';
import { renderWithRouter } from '~/mocks/renderWithRouter';
import { render, screen, waitFor } from '~/mocks/setup';
import { createMockCases } from '~/mocks/moderation/data';
import { ReportCaseCard } from './ReportCaseCard';

const TITLE_ID = 'case-title';

const buildCase = (overrides: Partial<Case> = {}): Case => ({
  ...createMockCases(1)[0],
  module: 'conversation',
  title: 'Retour sur la kermesse',
  authorId: 'author-1',
  status: 'PENDING',
  authorDisplayName: 'GROUDER Lucas',
  reports: [
    {
      id: 'r1',
      reporterId: 'u1',
      displayName: 'NOKA Louis',
      reason: 'HARASSMENT',
      comment: '',
      createdAt: '2026-11-05T10:00:00.000Z',
    },
    {
      id: 'r2',
      reporterId: 'u2',
      displayName: 'ROUX Léa',
      reason: 'HATRED',
      comment: '',
      createdAt: '2026-11-05T11:00:00.000Z',
    },
    {
      id: 'r3',
      reporterId: 'u1',
      displayName: 'NOKA Louis',
      reason: 'HARASSMENT',
      comment: '',
      createdAt: '2026-11-05T12:00:00.000Z',
    },
  ],
  ...overrides,
});

/** Render the card on screen: its directory lookups start. */
const renderVisible = async (reportCase: Case = buildCase()) => {
  render(
    <ReportCaseCard
      reportCase={reportCase}
      titleId={TITLE_ID}
      structureId="structure-1"
    />,
  );
  await screen.findByTestId('reports-case-card');
  scrollCardsIntoView();
};

const buildReporters = (count: number): Report[] =>
  Array.from({ length: count }, (_, i) => ({
    ...buildCase().reports[0],
    id: `r${i}`,
    reporterId: `u${i}`,
    displayName: `REPORTER ${i}`,
  }));

describe('ReportCaseCard', () => {
  beforeEach(() => {
    mockDirectory();
  });

  it('titles the card with the application and the content title', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase()}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    const heading = await screen.findByRole('heading', {
      // The platform common bundle is not served in tests: the app name stays its key
      name: 'Signalement - conversation - Retour sur la kermesse',
    });
    expect(heading).toHaveAttribute('id', TITLE_ID);
  });

  it('lists each reason and each reporter once', async () => {
    await renderVisible();

    expect(
      await screen.findByText('Harcèlement, Incitation à la haine'),
    ).toBeVisible();
    await waitFor(() =>
      expect(
        screen
          .getAllByTestId('reports-case-reporter-link')
          .map((link) => link.textContent),
      ).toEqual(['NOKA Louis', 'ROUX Léa']),
    );
  });

  it('links the author to the admin console and reporters to the directory', async () => {
    await renderVisible();

    expect(
      await screen.findByRole('link', { name: 'GROUDER Lucas' }),
    ).toHaveAttribute('href', '/admin/structure-1/users/list/author-1/details');
    const reporter = await screen.findByRole('link', { name: 'NOKA Louis' });
    expect(reporter.getAttribute('href')).toContain('u1');
  });

  it('shows the processing state of the case', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({ status: 'RESOURCE_KEPT' })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(await screen.findByTestId('reports-case-status')).toHaveTextContent(
      'Contenu conservé',
    );
  });

  it('still renders a case whose status and reason are unknown to the front', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({
          status: 'ARCHIVED' as Case['status'],
          reports: [
            {
              id: 'r1',
              reporterId: 'u1',
              displayName: 'NOKA Louis',
              reason: 'SPAM' as Report['reason'],
              comment: '',
              createdAt: '2026-11-05T10:00:00.000Z',
            },
          ],
        })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(await screen.findByTestId('reports-case-status')).toHaveTextContent(
      'ARCHIVED',
    );
    expect(screen.getByText('SPAM')).toBeVisible();
  });

  it('keeps homonyms apart and skips reporters without a name', async () => {
    const report = buildCase().reports[0];
    await renderVisible(
      buildCase({
        reports: [
          {
            ...report,
            id: 'r1',
            reporterId: 'u1',
            displayName: 'NOKA Louis',
          },
          {
            ...report,
            id: 'r2',
            reporterId: 'u2',
            displayName: 'NOKA Louis',
          },
          { ...report, id: 'r3', reporterId: 'u3', displayName: '' },
        ],
      }),
    );

    await waitFor(() =>
      expect(
        screen
          .getAllByTestId('reports-case-reporter-link')
          .map((link) => link.textContent),
      ).toEqual(['NOKA Louis', 'NOKA Louis']),
    );
  });

  it.each([
    [6, 'et 1 personne de plus'],
    [8, 'et 3 personnes de plus'],
  ])(
    'names 5 of %i reporters and counts the others, without looking them up',
    async (count, others) => {
      const requestedIds = mockDirectory();
      await renderVisible(buildCase({ reports: buildReporters(count) }));

      expect(
        await screen.findByRole('link', { name: 'REPORTER 4' }),
      ).toBeVisible();
      expect(
        screen.getByTestId('reports-case-reporters-others'),
      ).toHaveTextContent(new RegExp(`^${others}$`));
      expect(screen.queryByText('REPORTER 5')).not.toBeInTheDocument();
      // 5 reporters and the author
      expect(requestedIds).toHaveLength(6);
    },
  );

  it('counts no other reporter up to 5', async () => {
    await renderVisible(buildCase({ reports: buildReporters(5) }));

    expect(
      await screen.findByRole('link', { name: 'REPORTER 4' }),
    ).toBeVisible();
    expect(
      screen.queryByTestId('reports-case-reporters-others'),
    ).not.toBeInTheDocument();
  });

  it('names a deleted author "Compte supprimé", without link', async () => {
    mockDirectory({ 'author-1': null });
    await renderVisible();

    expect(await screen.findByText('Compte supprimé')).toBeVisible();
    expect(screen.queryByText('GROUDER Lucas')).not.toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-case-author-link'),
    ).not.toBeInTheDocument();
  });

  it('names a deleted reporter "Compte supprimé" and keeps the link of the others', async () => {
    mockDirectory({ u1: null });
    await renderVisible();

    expect(await screen.findByText('Compte supprimé')).toBeVisible();
    expect(screen.queryByText('NOKA Louis')).not.toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'ROUX Léa' })).toBeVisible();
  });

  it('knows an author without id is deleted, without asking', async () => {
    const requestedIds = mockDirectory();
    await renderVisible(buildCase({ authorId: null, reports: [] }));

    expect(await screen.findByText('Compte supprimé')).toBeVisible();
    expect(requestedIds).toEqual([]);
  });

  it('shows a dash for an author the copy does not know', async () => {
    await renderVisible(buildCase({ authorId: null, authorDisplayName: null }));

    expect(await screen.findByText('—')).toBeVisible();
    expect(screen.queryByText('Compte supprimé')).not.toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-case-author-link'),
    ).not.toBeInTheDocument();
  });

  it('asks nothing until the card gets close to the screen', async () => {
    const requestedIds = mockDirectory();
    render(
      <ReportCaseCard
        reportCase={buildCase()}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    // The author and two reporters
    expect(
      await screen.findAllByTestId('reports-user-name-skeleton'),
    ).toHaveLength(3);
    expect(
      screen.getByTestId('reports-user-avatar-skeleton'),
    ).toBeInTheDocument();
    expect(requestedIds).toEqual([]);

    scrollCardsIntoView();

    expect(
      await screen.findByRole('link', { name: 'GROUDER Lucas' }),
    ).toBeVisible();
  });

  it('asks once for a person shown on several cards', async () => {
    const requestedIds = mockDirectory();
    render(
      <>
        {['title-1', 'title-2'].map((titleId) => (
          <ReportCaseCard
            key={titleId}
            reportCase={buildCase()}
            titleId={titleId}
            structureId="structure-1"
          />
        ))}
      </>,
    );
    await screen.findAllByTestId('reports-case-card');
    scrollCardsIntoView();

    await waitFor(() =>
      expect(screen.getAllByTestId('reports-case-author-link')).toHaveLength(2),
    );
    expect([...requestedIds].sort()).toEqual(['author-1', 'u1', 'u2']);
  });

  it('keeps names and links when the directory fails', async () => {
    mockDirectoryFailure();
    await renderVisible();

    expect(
      await screen.findByRole('link', { name: 'GROUDER Lucas' }),
    ).toBeVisible();
    expect(
      await screen.findByRole('link', { name: 'NOKA Louis' }),
    ).toBeVisible();
  });

  it('shows a placeholder when the case has no report', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({ reports: [] })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(await screen.findAllByText('—')).toHaveLength(2);
  });

  const decisionBy = (
    status: Case['status'],
    createdAt = '2026-11-06T14:30:00',
  ): NonNullable<Case['decisions']>[number] => ({
    id: `d-${status}`,
    userId: 'adml-1',
    displayName: 'MARTIN Paul',
    status,
    comment: '',
    createdAt,
  });

  it.each([
    ['QUARANTINE', 'mis en quarantaine'],
    ['RESOURCE_KEPT', 'conservé'],
    ['RESOURCE_DELETED', 'supprimé'],
  ] as const)(
    'tells when and by whom the %s action was taken',
    async (status, action) => {
      render(
        <ReportCaseCard
          reportCase={buildCase({ status, decisions: [decisionBy(status)] })}
          titleId={TITLE_ID}
          structureId="structure-1"
        />,
      );

      expect(
        await screen.findByTestId('reports-case-decision'),
      ).toHaveTextContent(
        `Contenu ${action} le 06/11/2026 14:30 par MARTIN Paul.`,
      );
    },
  );

  it('tells the decision behind the current status, not an earlier one', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({
          status: 'RESOURCE_KEPT',
          decisions: [
            decisionBy('QUARANTINE', '2026-11-06T14:30:00'),
            decisionBy('RESOURCE_KEPT', '2026-11-07T09:15:00'),
          ],
        })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(
      await screen.findByTestId('reports-case-decision'),
    ).toHaveTextContent(
      'Contenu conservé le 07/11/2026 09:15 par MARTIN Paul.',
    );
  });

  it('follows the latest decision by date, whatever their order', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({
          status: 'RESOURCE_DELETED',
          decisions: [
            decisionBy('RESOURCE_DELETED', '2026-11-08T16:45:00'),
            decisionBy('QUARANTINE', '2026-11-06T14:30:00'),
          ],
        })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(
      await screen.findByTestId('reports-case-decision'),
    ).toHaveTextContent(
      'Contenu supprimé le 08/11/2026 16:45 par MARTIN Paul.',
    );
    expect(screen.getByTestId('reports-case-status')).toHaveTextContent(
      'Contenu supprimé',
    );
  });

  it('shows the status of the latest decision on the chip', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({
          // Case status not yet updated after the deletion
          status: 'QUARANTINE',
          decisions: [
            decisionBy('QUARANTINE', '2026-11-06T14:30:00'),
            decisionBy('RESOURCE_DELETED', '2026-11-08T16:45:00'),
          ],
        })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    expect(await screen.findByTestId('reports-case-status')).toHaveTextContent(
      'Contenu supprimé',
    );
    expect(screen.getByTestId('reports-case-decision')).toHaveTextContent(
      'Contenu supprimé le 08/11/2026 16:45 par MARTIN Paul.',
    );
  });

  it('has no decision line while no action was taken', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase({
          status: 'PENDING',
          decisions: [decisionBy('PENDING')],
        })}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    await screen.findByTestId('reports-case-status');
    expect(
      screen.queryByTestId('reports-case-decision'),
    ).not.toBeInTheDocument();
  });

  it('links the consult button to the case and describes it with the case title', async () => {
    renderWithRouter(
      '/',
      <ReportCaseCard
        reportCase={buildCase()}
        titleId={TITLE_ID}
        structureId="structure-1"
        consultHref="/reports/structure-1/cases/case-1"
      />,
    );

    const consult = await screen.findByRole('link', {
      name: 'Consulter le signalement',
    });
    expect(consult).toHaveAttribute(
      'href',
      '/reports/structure-1/cases/case-1',
    );
    expect(consult).toHaveAttribute('aria-describedby', TITLE_ID);
  });

  it('has no consult button without a link to the case', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase()}
        titleId={TITLE_ID}
        structureId="structure-1"
      />,
    );

    await screen.findByRole('heading', { level: 2 });
    expect(
      screen.queryByTestId('reports-case-consult-button'),
    ).not.toBeInTheDocument();
  });

  it('renders the title with the requested heading level', async () => {
    render(
      <ReportCaseCard
        reportCase={buildCase()}
        titleId={TITLE_ID}
        structureId="structure-1"
        titleComponent="h1"
      />,
    );

    expect(await screen.findByRole('heading', { level: 1 })).toHaveAttribute(
      'id',
      TITLE_ID,
    );
  });
});
