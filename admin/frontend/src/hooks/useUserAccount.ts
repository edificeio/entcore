import { usePerson } from '~/services';

/** What the directory knows of the account of an author or a reporter. */
export type UserAccount =
  | { status: 'loading' }
  | { status: 'deleted' }
  | {
      status: 'active';
      /** Main profile, e.g. `Teacher`; missing when the directory did not answer. */
      profile?: string;
    };

export interface UseUserAccountParams {
  /** Missing when the account was already deleted, or unknown, at the time of the report. */
  userId?: string | null;
  /** Name copied with the report. */
  displayName?: string | null;
  /** Whether to ask the directory now; the account stays loading until then. */
  enabled?: boolean;
}

/** Tell whether the account of a person still exists, along with their profile. */
export const useUserAccount = ({
  userId,
  displayName,
  enabled = true,
}: UseUserAccountParams): UserAccount => {
  const { data, isPending, isError } = usePerson(
    userId ?? '',
    enabled && !!userId,
  );

  // A name without id is a deleted account; without a name either, nothing is known
  if (!userId) return { status: displayName ? 'deleted' : 'active' };
  // When in doubt, do not call an account deleted
  if (isError) return { status: 'active' };
  if (isPending) return { status: 'loading' };
  if (data === null) return { status: 'deleted' };
  return { status: 'active', profile: data.type?.[0] ?? undefined };
};
