import { renderHook } from '@testing-library/react';
import { useWayfFavicon } from './useWayfFavicon';

vi.mock('~/assets/favicon.svg', () => ({ default: '/fallback-favicon.svg' }));

type ProbeImage = { onload?: () => void; onerror?: () => void; src: string };

describe('useWayfFavicon', () => {
  let link: HTMLLinkElement;
  let probe: ProbeImage;

  beforeEach(() => {
    link = document.createElement('link');
    link.id = 'favicon';
    document.head.appendChild(link);
    vi.stubGlobal(
      'Image',
      vi.fn(() => {
        probe = { src: '' };
        return probe;
      }),
    );
  });

  afterEach(() => {
    link.remove();
    vi.unstubAllGlobals();
  });

  it('uses the theme favicon when it loads', () => {
    renderHook(() => useWayfFavicon('theme-open-ent'));
    expect(probe.src).toBe(
      '/assets/themes/theme-open-ent/img/illustrations/favicon.ico',
    );
    probe.onload?.();
    expect(link.getAttribute('href')).toBe(probe.src);
  });

  it('falls back on the bundled favicon when the theme has none', () => {
    renderHook(() => useWayfFavicon('theme-open-ent'));
    probe.onerror?.();
    expect(link.getAttribute('href')).toBe('/fallback-favicon.svg');
  });

  it('falls back on the bundled favicon without theme', () => {
    renderHook(() => useWayfFavicon(undefined));
    expect(link.getAttribute('href')).toBe('/fallback-favicon.svg');
  });
});
