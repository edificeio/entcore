import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { RichContent } from './RichContent';

// The editor chunk never arrives: the loading state stays on screen
vi.mock('./RichContentBody', () => new Promise(() => {}));

describe('RichContent while the editor loads', () => {
  it('announces that the content is loading', async () => {
    render(<RichContent content={{ type: 'doc', content: [] }} />);

    // A status region is read out from its content, not named
    expect(
      await screen.findByText('Chargement du contenu…'),
    ).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveAttribute(
      'data-testid',
      'reports-content-body-loading',
    );
  });
});
