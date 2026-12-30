import { beforeEach, describe, expect, it } from 'vitest';

import {
  mockDirectory,
  mockDirectoryFailure,
  scrollCardsIntoView,
} from '~/mocks/directory';
import { render, screen } from '~/mocks/setup';
import { type Reason, type Report } from '~/models';
import { ReportCard } from './ReportCard';

const buildReport = (overrides: Partial<Report> = {}): Report => ({
  id: 'r1',
  reporterId: 'u1',
  displayName: 'MARTIN Léa',
  reason: 'VIOLENT_SCORNFUL',
  comment: 'Ligne 1\nLigne 2',
  createdAt: '2026-09-28T14:02:00',
  ...overrides,
});

/** Render the card on screen: its directory lookup starts. */
const renderVisible = async (report: Report = buildReport()) => {
  render(<ReportCard report={report} />);
  await screen.findByTestId('reports-report-card');
  scrollCardsIntoView();
};

describe('ReportCard', () => {
  beforeEach(() => {
    mockDirectory();
  });

  it('links the reporter name to the directory', async () => {
    await renderVisible();

    const link = await screen.findByRole('link', { name: 'MARTIN Léa' });
    expect(link.getAttribute('href')).toContain('u1');
    expect(link.getAttribute('href')).not.toContain('/admin/');
  });

  it('shows the report date, time and reason', async () => {
    render(<ReportCard report={buildReport()} />);

    const card = await screen.findByTestId('reports-report-card');
    expect(card).toHaveTextContent('Signalé le : 28/09/2026 14:02');
    expect(card).toHaveTextContent(
      'Motif du signalement : Contenu violent ou méprisant',
    );
  });

  it('keeps the line breaks of the comment', async () => {
    render(<ReportCard report={buildReport()} />);

    const comment = await screen.findByTestId('reports-report-comment');
    expect(comment.textContent).toBe('Ligne 1\nLigne 2');
    expect(comment).toHaveStyle({ whiteSpace: 'pre-line' });
  });

  it('shows a dash for an empty comment', async () => {
    render(<ReportCard report={buildReport({ comment: '' })} />);

    expect(
      await screen.findByTestId('reports-report-comment'),
    ).toHaveTextContent('—');
  });

  it('shows a dash without link for a reporter without name', async () => {
    await renderVisible(buildReport({ displayName: '' }));

    expect(await screen.findByText('Enseignant')).toBeVisible();
    expect(screen.getByTestId('reports-report-reporter')).toHaveTextContent(
      '—',
    );
    expect(
      screen.queryByTestId('reports-report-reporter-link'),
    ).not.toBeInTheDocument();
  });

  it('puts the comment under its label', async () => {
    render(<ReportCard report={buildReport()} />);

    const comment = await screen.findByTestId('reports-report-comment');
    const label = comment.previousElementSibling;
    expect(label).toHaveTextContent('Commentaire :');
    // Both are blocks: the comment starts on the line after its label
    expect(label).not.toHaveStyle({ display: 'inline' });
    expect(comment).not.toHaveStyle({ display: 'inline' });
  });

  it('draws a horizontal separator on small screens', async () => {
    // No matchMedia in jsdom: the card renders as on screens below md
    render(<ReportCard report={buildReport()} />);

    expect(await screen.findByRole('separator')).not.toHaveAttribute(
      'aria-orientation',
      'vertical',
    );
  });

  it('shows an unknown reason as is', async () => {
    render(<ReportCard report={buildReport({ reason: 'SPAM' as Reason })} />);

    expect(await screen.findByTestId('reports-report-card')).toHaveTextContent(
      'Motif du signalement : SPAM',
    );
  });

  it('shows the profile of the reporter under their name', async () => {
    mockDirectory({ u1: 'Student' });
    await renderVisible();

    expect(await screen.findByText('Élève')).toHaveAttribute(
      'data-testid',
      'reports-report-reporter-profile',
    );
  });

  it('names a deleted reporter "Compte supprimé", without link nor profile', async () => {
    mockDirectory({ u1: null });
    await renderVisible();

    expect(await screen.findByText('Compte supprimé')).toBeVisible();
    expect(screen.queryByText('MARTIN Léa')).not.toBeInTheDocument();
    expect(screen.queryByRole('link')).not.toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-report-reporter-profile'),
    ).not.toBeInTheDocument();
  });

  it('shows skeletons, and asks nothing, until the card gets close to the screen', async () => {
    const requestedIds = mockDirectory();
    render(<ReportCard report={buildReport()} />);

    expect(
      await screen.findByTestId('reports-user-name-skeleton'),
    ).toBeInTheDocument();
    expect(
      screen.getByTestId('reports-user-avatar-skeleton'),
    ).toBeInTheDocument();
    expect(screen.queryByText('MARTIN Léa')).not.toBeInTheDocument();
    expect(requestedIds).toEqual([]);

    scrollCardsIntoView();

    expect(await screen.findByText('MARTIN Léa')).toBeVisible();
    expect(
      screen.queryByTestId('reports-user-name-skeleton'),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByTestId('reports-user-avatar-skeleton'),
    ).not.toBeInTheDocument();
    expect(requestedIds).toEqual(['u1']);
  });

  it('keeps the name and link of the reporter when the directory fails', async () => {
    mockDirectoryFailure();
    await renderVisible();

    expect(
      await screen.findByRole('link', { name: 'MARTIN Léa' }),
    ).toBeVisible();
    expect(
      screen.queryByTestId('reports-report-reporter-profile'),
    ).not.toBeInTheDocument();
  });
});
