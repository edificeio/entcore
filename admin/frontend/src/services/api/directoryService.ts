import { odeServices } from '@edifice.io/client';

import { type Person } from '~/models';

interface PersonResponse {
  status: string;
  result?: Person[];
}

/**
 * Creates a directory service with the specified base URL.
 *
 * @param baseURL The base URL of the userbook API.
 * @returns A service to look people up.
 */
export const createDirectoryService = (baseURL: string) => ({
  /**
   * Load a person, or null when their account no longer exists.
   * Someone the connected user may not see is still returned, with less information.
   */
  async getPerson(id: string): Promise<Person | null> {
    const response = await odeServices
      .http()
      .get<PersonResponse>(
        `${baseURL}/api/person?id=${encodeURIComponent(id)}`,
      );
    // Anything but a clear answer is a failure: it must not read as a deleted account
    if (response?.status !== 'ok' || !Array.isArray(response.result)) {
      throw new Error('directory.person.error');
    }
    return response.result[0] ?? null;
  },
});
