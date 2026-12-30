import { act } from '@testing-library/react';
import { HttpResponse, http } from 'msw';
import { mockAllIsIntersecting } from 'react-intersection-observer/test-utils';

import { queryClient } from '~/providers';
import { server } from './server';

/**
 * Answer the directory lookups of a test, and record the ids asked for.
 * People keep their session-long cache otherwise: it is emptied first.
 *
 * @param people Profile of each existing person, null for a deleted account. Others are teachers.
 */
export const mockDirectory = (people: Record<string, string | null> = {}) => {
  queryClient.clear();
  const requestedIds: string[] = [];
  server.use(
    http.get('/userbook/api/person', ({ request }) => {
      const id = new URL(request.url).searchParams.get('id');
      // The connected user: left to the default handler
      if (!id) return undefined;
      requestedIds.push(id);
      const profile = id in people ? people[id] : 'Teacher';
      return HttpResponse.json({
        status: 'ok',
        result: profile === null ? [] : [{ id, type: [profile] }],
      });
    }),
  );
  return requestedIds;
};

/** Directory out of order: every lookup of a person fails. */
export const mockDirectoryFailure = () => {
  queryClient.clear();
  server.use(
    http.get('/userbook/api/person', ({ request }) =>
      new URL(request.url).searchParams.has('id')
        ? HttpResponse.json({ error: 'oops' }, { status: 500 })
        : undefined,
    ),
  );
};

/** Bring every rendered card on screen, which starts its directory lookups. */
export const scrollCardsIntoView = () => act(() => mockAllIsIntersecting(true));
