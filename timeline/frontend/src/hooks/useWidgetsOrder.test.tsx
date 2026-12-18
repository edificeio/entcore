import { HttpResponse, http } from 'msw';
import { renderHook, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { server } from '~/mocks/server';
import { WIDGETS_ORDER_URL } from '~/services';
import widgetsDefaultOrder from '~/config/widgets.json';
import { useWidgetsOrder } from './useWidgetsOrder';

const wrapper = ({ children }: { children: React.ReactNode }) => (
  <QueryClientProvider
    client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
  >
    {children}
  </QueryClientProvider>
);

const renderOrder = async () => {
  const hook = renderHook(() => useWidgetsOrder(), { wrapper });
  await waitFor(() => expect(hook.result.current.isLoading).toBe(false));
  return hook.result.current.order;
};

describe('useWidgetsOrder', () => {
  it('uses the order provided by the project', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json([{ name: 'cantine-widget', fullWidth: true }]),
      ),
    );

    expect(await renderOrder()).toEqual([
      { name: 'cantine-widget', fullWidth: true },
    ]);
  });

  it('uses the order of the current hostname', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json({
          default: [{ name: 'rss-widget' }],
          [window.location.hostname]: [{ name: 'agenda-widget' }],
        }),
      ),
    );

    expect(await renderOrder()).toEqual([{ name: 'agenda-widget' }]);
  });

  it('uses the default order for a hostname the file does not list', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json({
          'default': [{ name: 'rss-widget' }],
          'other.example.fr': [{ name: 'agenda-widget' }],
        }),
      ),
    );

    expect(await renderOrder()).toEqual([{ name: 'rss-widget' }]);
  });

  it('falls back to the default order when the project provides none', async () => {
    server.use(
      http.get(
        WIDGETS_ORDER_URL,
        () => new HttpResponse(null, { status: 404 }),
      ),
    );

    expect(await renderOrder()).toEqual(widgetsDefaultOrder);
  });

  it('falls back to the default order when the file is invalid', async () => {
    server.use(http.get(WIDGETS_ORDER_URL, () => HttpResponse.json({ a: 1 })));

    expect(await renderOrder()).toEqual(widgetsDefaultOrder);
  });

  it('keeps the profiles a widget is displayed for by default', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json([
          { name: 'communities-widget', defaultVisibleFor: ['Teacher'] },
        ]),
      ),
    );

    expect(await renderOrder()).toEqual([
      { name: 'communities-widget', defaultVisibleFor: ['Teacher'] },
    ]);
  });

  it('falls back to the default order when the profiles are invalid', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json([
          { name: 'communities-widget', defaultVisibleFor: 'Teacher' },
        ]),
      ),
    );

    expect(await renderOrder()).toEqual(widgetsDefaultOrder);
  });

  describe('with an order of its own (CRNA homepage)', () => {
    const crnaOrder = [{ name: 'avantages-widget' }];

    const renderOwnOrder = async () => {
      const hook = renderHook(() => useWidgetsOrder({ fallback: crnaOrder }), {
        wrapper,
      });
      await waitFor(() => expect(hook.result.current.isLoading).toBe(false));
      return hook.result.current.order;
    };

    it('uses the order of the current hostname', async () => {
      server.use(
        http.get(WIDGETS_ORDER_URL, () =>
          HttpResponse.json({
            default: [{ name: 'rss-widget' }],
            [window.location.hostname]: [{ name: 'stop-3018-widget' }],
          }),
        ),
      );

      expect(await renderOwnOrder()).toEqual([{ name: 'stop-3018-widget' }]);
    });

    it('ignores the default order of the file', async () => {
      server.use(
        http.get(WIDGETS_ORDER_URL, () =>
          HttpResponse.json({ default: [{ name: 'rss-widget' }] }),
        ),
      );

      expect(await renderOwnOrder()).toEqual(crnaOrder);
    });

    it('ignores a bare array, the default order of the former format', async () => {
      server.use(
        http.get(WIDGETS_ORDER_URL, () =>
          HttpResponse.json([{ name: 'rss-widget' }]),
        ),
      );

      expect(await renderOwnOrder()).toEqual(crnaOrder);
    });

    it('uses its own order when the project provides no file', async () => {
      server.use(
        http.get(
          WIDGETS_ORDER_URL,
          () => new HttpResponse(null, { status: 404 }),
        ),
      );

      expect(await renderOwnOrder()).toEqual(crnaOrder);
    });
  });
});
