/**
 * jsdom has no `window.matchMedia`, which the Edifice editor reads: call it in
 * the tests rendering the real editor.
 */
export const stubMatchMedia = () =>
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    value: (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => {},
      removeListener: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
      dispatchEvent: () => false,
    }),
  });
