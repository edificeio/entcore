import { describe, expect, it, vi } from 'vitest';

import { render, screen } from '~/mocks/setup';
import { RichContentErrorBoundary } from './RichContentErrorBoundary';

const Child = ({ fail }: { fail: boolean }) => {
  if (fail) throw new Error('editor exploded');
  return <p>contenu</p>;
};

describe('RichContentErrorBoundary', () => {
  it('logs the failure and recovers when the content changes', async () => {
    const log = vi.spyOn(console, 'error').mockImplementation(() => {});

    const { rerender } = render(
      <RichContentErrorBoundary resetKey="a" fallback={<p>repli</p>}>
        <Child fail />
      </RichContentErrorBoundary>,
    );
    expect(await screen.findByText('repli')).toBeInTheDocument();
    expect(log).toHaveBeenCalledWith(
      '[RichContent] the copy could not be rendered',
      expect.objectContaining({ message: 'editor exploded' }),
      expect.anything(),
    );

    // Another case shown by the same page: the editor gets another chance
    rerender(
      <RichContentErrorBoundary resetKey="b" fallback={<p>repli</p>}>
        <Child fail={false} />
      </RichContentErrorBoundary>,
    );
    expect(await screen.findByText('contenu')).toBeInTheDocument();
  });
});
