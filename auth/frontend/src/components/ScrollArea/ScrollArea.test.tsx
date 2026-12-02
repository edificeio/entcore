import { fireEvent, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { render, screen } from '~/mocks/setup';
import { ScrollArea } from '.';

const setScrollMetrics = (
  el: HTMLElement,
  metrics: { scrollTop: number; clientHeight: number; scrollHeight: number },
) => {
  Object.entries(metrics).forEach(([key, value]) =>
    Object.defineProperty(el, key, { value, configurable: true }),
  );
};

const shadows = (container: HTMLElement) => ({
  top: container.querySelector('.wayf-scroll-area__shadow--top'),
  bottom: container.querySelector('.wayf-scroll-area__shadow--bottom'),
});

describe('ScrollArea', () => {
  it('renders its children', () => {
    render(
      <ScrollArea>
        <p>content</p>
      </ScrollArea>,
    );
    expect(screen.getByText('content')).toBeTruthy();
  });

  it('only shows the shadow of the side where content is hidden', () => {
    const { container } = render(
      <ScrollArea>
        <p>content</p>
      </ScrollArea>,
    );
    const viewport = container.querySelector(
      '.wayf-scroll-area__viewport',
    ) as HTMLElement;
    const { top, bottom } = shadows(container);

    setScrollMetrics(viewport, {
      scrollTop: 0,
      clientHeight: 100,
      scrollHeight: 300,
    });
    fireEvent.scroll(viewport);
    expect(top?.getAttribute('data-visible')).toBe('false');
    expect(bottom?.getAttribute('data-visible')).toBe('true');

    setScrollMetrics(viewport, {
      scrollTop: 200,
      clientHeight: 100,
      scrollHeight: 300,
    });
    fireEvent.scroll(viewport);
    expect(top?.getAttribute('data-visible')).toBe('true');
    expect(bottom?.getAttribute('data-visible')).toBe('false');
  });

  it('shows no shadow when the content fits', () => {
    const { container } = render(
      <ScrollArea>
        <p>content</p>
      </ScrollArea>,
    );
    const viewport = container.querySelector(
      '.wayf-scroll-area__viewport',
    ) as HTMLElement;
    setScrollMetrics(viewport, {
      scrollTop: 0,
      clientHeight: 300,
      scrollHeight: 300,
    });
    fireEvent.scroll(viewport);
    const { top, bottom } = shadows(container);
    expect(top?.getAttribute('data-visible')).toBe('false');
    expect(bottom?.getAttribute('data-visible')).toBe('false');
  });

  it('goes back to the top when the reset key changes, keeping the previous offset', () => {
    const { container, rerender } = render(
      <ScrollArea resetKey={0}>
        <p>content</p>
      </ScrollArea>,
    );
    const viewport = container.querySelector(
      '.wayf-scroll-area__viewport',
    ) as HTMLElement;
    Object.defineProperty(viewport, 'scrollTop', {
      value: 120,
      writable: true,
      configurable: true,
    });
    fireEvent.scroll(viewport);

    rerender(
      <ScrollArea resetKey={1}>
        <p>content</p>
      </ScrollArea>,
    );

    expect(viewport.scrollTop).toBe(0);
    expect(viewport.style.getPropertyValue('--wayf-scroll-offset')).toBe(
      '120px',
    );
  });

  it('keeps the scroll position when the reset key does not change', () => {
    const { container, rerender } = render(
      <ScrollArea resetKey={0}>
        <p>content</p>
      </ScrollArea>,
    );
    const viewport = container.querySelector(
      '.wayf-scroll-area__viewport',
    ) as HTMLElement;
    Object.defineProperty(viewport, 'scrollTop', {
      value: 120,
      writable: true,
      configurable: true,
    });
    fireEvent.scroll(viewport);

    rerender(
      <ScrollArea resetKey={0}>
        <p>other content</p>
      </ScrollArea>,
    );

    expect(viewport.scrollTop).toBe(120);
  });

  it('hides the shadow once removed content makes everything fit', async () => {
    const { container, rerender } = render(
      <ScrollArea>
        <p>header</p>
        <p>going away</p>
      </ScrollArea>,
    );
    const viewport = container.querySelector(
      '.wayf-scroll-area__viewport',
    ) as HTMLElement;
    const { bottom } = shadows(container);

    setScrollMetrics(viewport, {
      scrollTop: 0,
      clientHeight: 100,
      scrollHeight: 300,
    });
    fireEvent.scroll(viewport);
    expect(bottom?.getAttribute('data-visible')).toBe('true');

    // The removed element did not resize any observed box, only the
    // scrollable height changes.
    setScrollMetrics(viewport, {
      scrollTop: 0,
      clientHeight: 100,
      scrollHeight: 100,
    });
    rerender(
      <ScrollArea>
        <p>header</p>
      </ScrollArea>,
    );

    await waitFor(() =>
      expect(bottom?.getAttribute('data-visible')).toBe('false'),
    );
  });
});
