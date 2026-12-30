import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { beforeEach, describe, expect, it } from 'vitest';

import { resetModerationMocks } from '~/mocks/moderation/handlers';
import { render, screen, waitFor } from '~/mocks/setup';
import { queryClient } from '~/providers';
import { Component } from './ReportCase';

const CASE_ID = 'case-0000-4000-8000-000000000001';

const renderPage = (caseId = CASE_ID) => {
  const router = createMemoryRouter(
    [{ path: 'reports/:structureid/cases/:caseId', element: <Component /> }],
    { initialEntries: [`/reports/structure-1/cases/${caseId}`] },
  );
  return render(<RouterProvider router={router} />);
};

describe('ReportCase page', () => {
  beforeEach(() => {
    resetModerationMocks();
    queryClient.clear();
  });

  it.each([
    ['pending', 'case-0000-4000-8000-000000000001', 'pending'],
    ['deleted', 'case-0000-4000-8000-000000000004', 'settled'],
    // Still processable, yet listed in the processed tab
    ['kept', 'case-0000-4000-8000-000000000005', 'settled'],
  ])(
    'links back to the tab of the reports list holding a %s case',
    async (_status, caseId, tab) => {
      renderPage(caseId);

      // The tab is only known once the case is loaded
      await screen.findByRole('heading', { level: 1 });
      expect(
        screen.getByRole('link', {
          name: 'Retour à la liste des signalements',
        }),
      ).toHaveAttribute('href', `/reports/structure-1?tab=${tab}`);
    },
  );

  it('links back to the pending tab when the case cannot be loaded', async () => {
    renderPage('unknown-case');

    await screen.findByRole('alert');
    expect(
      screen.getByRole('link', { name: 'Retour à la liste des signalements' }),
    ).toHaveAttribute('href', '/reports/structure-1?tab=pending');
  });

  it('links to the processing page of the case', async () => {
    renderPage();

    const link = await screen.findByRole('link', {
      name: 'Traiter le signalement',
    });
    expect(link).toHaveAttribute(
      'href',
      `/reports/structure-1/cases/${CASE_ID}/process`,
    );
    expect(link).toHaveAttribute('data-testid', 'report-case-process-button');
  });

  it('hides the process button once the content is deleted', async () => {
    // Mock case n°4: its content is deleted
    renderPage('case-0000-4000-8000-000000000004');

    await screen.findByRole('heading', { level: 1 });
    expect(
      screen.queryByRole('link', { name: 'Traiter le signalement' }),
    ).not.toBeInTheDocument();
  });

  it('offers the process button on a kept content', async () => {
    // Mock case n°5: its content is kept
    renderPage('case-0000-4000-8000-000000000005');

    expect(
      await screen.findByRole('link', { name: 'Traiter le signalement' }),
    ).toBeVisible();
  });

  it('loads the case from the URL and names the page after it', async () => {
    renderPage();

    expect(
      await screen.findByRole('heading', {
        level: 1,
        name: 'Signalement - blog - Retour sur la kermesse #1',
      }),
    ).toBeVisible();
    await waitFor(() =>
      expect(document.title).toMatch(/^Retour sur la kermesse #1 - /),
    );
  });
});
