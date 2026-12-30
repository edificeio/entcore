import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';

import { server } from '~/mocks/server';
import { directoryService } from '.';

const answer = (body: object, status = 200) =>
  server.use(
    http.get('/userbook/api/person', () => HttpResponse.json(body, { status })),
  );

describe('directoryService.getPerson', () => {
  it('asks for the given person', async () => {
    let requestedId: string | null = null;
    server.use(
      http.get('/userbook/api/person', ({ request }) => {
        requestedId = new URL(request.url).searchParams.get('id');
        return HttpResponse.json({
          status: 'ok',
          result: [{ id: 'u1', type: ['Student'] }],
        });
      }),
    );

    expect(await directoryService.getPerson('u1')).toMatchObject({
      id: 'u1',
      type: ['Student'],
    });
    expect(requestedId).toBe('u1');
  });

  it('returns null when the account no longer exists', async () => {
    answer({ status: 'ok', result: [] });

    expect(await directoryService.getPerson('gone')).toBeNull();
  });

  // A failure must never read as a deleted account
  it.each([
    ['an HTTP error', { error: 'oops' }, 500],
    ['an error status', { status: 'error' }, 200],
  ])('fails on %s', async (_, body, status) => {
    answer(body, status);

    await expect(directoryService.getPerson('u1')).rejects.toBeDefined();
  });
});
