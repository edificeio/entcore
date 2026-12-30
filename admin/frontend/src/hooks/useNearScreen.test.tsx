import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { useNearScreen } from './useNearScreen';

const Card = () => {
  const { ref } = useNearScreen();
  return <div ref={ref} data-testid="card" />;
};

describe('useNearScreen', () => {
  // In the iframe of the admin console, the margin only works with the document as root
  it('watches a 200px margin around the document', async () => {
    render(<Card />);
    await screen.findByTestId('card');

    const [, options] = vi.mocked(window.IntersectionObserver).mock.lastCall!;
    expect(options?.root).toBe(document);
    expect(options?.rootMargin).toBe('200px');
  });
});
