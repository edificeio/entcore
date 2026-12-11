import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { RichContent } from './RichContent';

// The editor chunk never arrives: the loading state stays on screen
vi.mock('./RichContentBody', () => new Promise(() => {}));

const DOC = { type: 'doc', content: [] };

describe('RichContent while the editor loads', () => {
  it('shows placeholders and fills an existing status region', async () => {
    render(<RichContent content={DOC} />);

    // Waits for the admin i18n bundle, loaded asynchronously
    await screen.findByText('Chargement du contenu…');
    expect(screen.getByTestId('reports-content-body-loading')).toBeVisible();
    // The region is mounted with the component, so that the text set in it
    // is announced: a region mounted with its text often is not
    const status = screen.getByRole('status');
    expect(status).toHaveAttribute(
      'data-testid',
      'reports-content-body-status',
    );
    expect(status).toHaveTextContent('Chargement du contenu…');
  });

  it('only accepts extensions through a lazy body', () => {
    // Extensions passed here would be dropped, or would pull the editor
    // into the main bundle
    // @ts-expect-error extensions are not a prop of RichContent
    const element = <RichContent content={DOC} extensions={[]} />;
    expect(element).toBeTruthy();
  });
});
