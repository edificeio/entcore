import { EdificeClientProvider } from '@edifice.io/react';
import { ModerationProvider } from '@edifice.io/react/moderation';
import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import {
  createMemoryRouter,
  LoaderFunctionArgs,
  RouterProvider,
  useRouteError,
} from 'react-router-dom';
import { mockFullMessage } from '~/mocks';
import { server } from '~/mocks/server';
import '~/mocks/setup';
import { queryClient } from '~/providers';
import { baseUrl, messageQueryKeys } from '~/services';
import { Component, loader } from './Message';

// Out of scope here, and it triggers requests that are not mocked
vi.mock('~/hooks/useAdditionalRecipients', () => ({
  useAdditionalRecipients: () => ({ recipients: undefined }),
}));
vi.mock('~/features/message/Message', () => ({
  Message: () => <div data-testid="message" />,
}));
vi.mock('~/features/message/MessageSkeleton', () => ({
  MessageSkeleton: () => <div data-testid="message-skeleton" />,
}));

// Lost by a circular import (~/providers -> ~/services) when loaded from the tests setup
vi.mock('~/services', async (importOriginal) => ({
  ...(await importOriginal<typeof import('~/services')>()),
  useSignaturePreferences: () => ({ data: undefined, isPending: false }),
}));

const ErrorPage = () => (
  <div data-testid="page-error">{JSON.stringify(useRouteError())}</div>
);

const renderMessagePage = async () => {
  // The router cannot run the loader itself: jsdom's AbortSignal is rejected by
  // Node's Request. So run it here, and hydrate the router with its result.
  const params = { folderId: 'inbox', messageId: mockFullMessage.id };
  const loaderData = await loader(queryClient)({
    params,
  } as unknown as LoaderFunctionArgs);

  const router = createMemoryRouter(
    [
      {
        id: 'message',
        path: ':folderId/message/:messageId',
        loader: () => loaderData,
        element: <Component />,
        errorElement: <ErrorPage />,
      },
    ],
    {
      initialEntries: [`/inbox/message/${mockFullMessage.id}`],
      hydrationData: { loaderData: { message: loaderData } },
    },
  );

  render(
    <QueryClientProvider client={queryClient}>
      <EdificeClientProvider params={{ app: 'conversation' }}>
        <ModerationProvider>
          <RouterProvider router={router} />
        </ModerationProvider>
      </EdificeClientProvider>
    </QueryClientProvider>,
  );
};

describe('Message page', () => {
  beforeEach(() => {
    queryClient.removeQueries({ queryKey: messageQueryKeys.all() });
    window.scrollTo = vi.fn() as typeof window.scrollTo;
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('displays the message once loaded', async () => {
    await renderMessagePage();

    // The page remounts the message once loaded, so always query a fresh element
    await waitFor(() =>
      expect(screen.getByTestId('message')).toBeInTheDocument(),
    );
  });

  it.each([400, 401, 404])(
    'displays the error page when the message cannot be loaded (HTTP %i)',
    async (status) => {
      // React logs errors caught by an error boundary
      vi.spyOn(console, 'error').mockImplementation(() => {});
      server.use(
        http.get(`${baseUrl}/api/messages/:messageId`, () =>
          HttpResponse.json({ error: 'message.not.found' }, { status }),
        ),
      );

      await renderMessagePage();

      expect(await screen.findByTestId('page-error')).toHaveTextContent(
        'message.not.found',
      );
      expect(screen.queryByTestId('message-skeleton')).not.toBeInTheDocument();
    },
  );
});
