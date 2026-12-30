import { queryOptions, useQuery } from '@tanstack/react-query';

import { directoryService } from '../api';

export const directoryQueryOptions = {
  /**
   * One request per person and per session, however many cards show them.
   * Kept apart from the cases, whose cache is dropped after each decision.
   */
  getPerson: (id: string) =>
    queryOptions({
      queryKey: ['directory', 'person', id] as const,
      queryFn: () => directoryService.getPerson(id),
      staleTime: Infinity,
      gcTime: Infinity,
    }),
};

export const usePerson = (id: string, enabled: boolean) =>
  useQuery({ ...directoryQueryOptions.getPerson(id), enabled });
