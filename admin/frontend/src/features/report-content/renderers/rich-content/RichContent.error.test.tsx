import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { RichContent } from './RichContent';

// The editor chunk fails to load (redeployed admin, network)
vi.mock('./RichContentBody', () => {
  throw new Error('chunk failed');
});

describe('RichContent when the editor fails', () => {
  it('shows the raw copy instead of breaking the page', async () => {
    // React logs the error caught by the boundary
    vi.spyOn(console, 'error').mockImplementation(() => {});

    render(
      <RichContent
        content={{
          type: 'doc',
          content: [{ type: 'text', text: 'touloulou' }],
        }}
      />,
    );

    expect(
      await screen.findByText(
        "Le contenu n'a pas pu être mis en forme. Voici la copie brute :",
      ),
    ).toHaveAttribute('data-testid', 'reports-content-render-error');
    expect(screen.getByTestId('reports-content-raw')).toHaveTextContent(
      'touloulou',
    );
  });
});
