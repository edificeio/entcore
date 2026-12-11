import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { beforeEach, describe, expect, it } from 'vitest';

import { resetModerationMocks } from '~/mocks/moderation/handlers';
import { fireEvent, render, screen, waitFor } from '~/mocks/setup';
import { queryClient } from '~/providers';
import { Component, loader } from './Reports';

const CASE_ID = '4a4a9263-37e8-481c-8167-307d5ec4a6c5';

const renderPage = (url: string) => {
  const router = createMemoryRouter(
    [
      { path: 'reports/:structureid', loader, element: <Component /> },
      {
        path: 'reports/:structureid/cases/:caseId',
        element: <div data-testid="case-detail-page" />,
      },
    ],
    { initialEntries: [url] },
  );
  return { router, ...render(<RouterProvider router={router} />) };
};

describe('Reports page', () => {
  beforeEach(() => {
    resetModerationMocks();
    queryClient.clear();
  });

  it('opens the processed tab from the URL', async () => {
    renderPage('/reports/structure-1?tab=settled');

    expect(await screen.findByTestId('reports-tab-settled')).toHaveAttribute(
      'aria-selected',
      'true',
    );
  });

  it('falls back to the pending tab on a missing or unknown tab', async () => {
    renderPage('/reports/structure-1?tab=nope');

    expect(await screen.findByTestId('reports-tab-pending')).toHaveAttribute(
      'aria-selected',
      'true',
    );
  });

  it('writes the selected tab in the URL', async () => {
    const { router } = renderPage('/reports/structure-1');

    fireEvent.click(await screen.findByTestId('reports-tab-settled'));

    await waitFor(() =>
      expect(router.state.location.search).toBe('?tab=settled'),
    );
    expect(screen.getByTestId('reports-tab-settled')).toHaveAttribute(
      'aria-selected',
      'true',
    );
  });

  it('redirects a direct link to the case detail page, replacing the link entry', async () => {
    const { router } = renderPage(`/reports/structure-1?case=${CASE_ID}`);

    expect(await screen.findByTestId('case-detail-page')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe(
      `/reports/structure-1/cases/${CASE_ID}`,
    );
    expect(router.state.location.search).toBe('');
    // Going back must not land on the link again, which would redirect once more
    expect(router.state.historyAction).toBe('REPLACE');
  });

  it.each(['', '../../other-endpoint', 'not-a-uuid'])(
    'stays on the list with an empty or invalid case "%s"',
    async (caseId) => {
      const { router } = renderPage(
        `/reports/structure-1?case=${encodeURIComponent(caseId)}`,
      );

      expect(await screen.findByTestId('reports-tab-pending')).toBeVisible();
      expect(router.state.location.pathname).toBe('/reports/structure-1');
    },
  );
});
