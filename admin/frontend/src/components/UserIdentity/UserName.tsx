import Box from '@mui/material/Box';
import Link from '@mui/material/Link';
import Skeleton from '@mui/material/Skeleton';
import visuallyHidden from '@mui/utils/visuallyHidden';

import { EMPTY_VALUE } from '~/components/InfoRow';
import { useI18n } from '~/hooks/useI18n';
import { type UserAccount } from '~/hooks/useUserAccount';

/** Width of an average name. */
const SKELETON_WIDTH = 120;

export interface UserNameProps {
  account: UserAccount;
  displayName?: string | null;
  /** Page of the person; never linked for a deleted account. */
  href?: string;
  /** Shown when the person has no name. */
  fallback?: string;
  /** Test id of the link. */
  linkTestId?: string;
}

/** Name of a person, linked to their page as long as their account exists. */
export const UserName = ({
  account,
  displayName,
  href,
  fallback = EMPTY_VALUE,
  linkTestId,
}: UserNameProps) => {
  const { t } = useI18n();

  if (account.status === 'loading') {
    return (
      <>
        <Skeleton
          component="span"
          variant="text"
          width={SKELETON_WIDTH}
          sx={{ display: 'inline-block', maxWidth: '100%' }}
          data-testid="reports-user-name-skeleton"
        />
        <Box component="span" sx={visuallyHidden}>
          {t('reports.user.loading')}
        </Box>
      </>
    );
  }

  if (account.status === 'deleted') {
    return (
      <span data-testid="reports-user-deleted">
        {t('reports.user.deleted')}
      </span>
    );
  }
  if (!displayName) return fallback;
  if (!href) return displayName;

  return (
    <Link href={href} data-testid={linkTestId} target="_top">
      {displayName}
    </Link>
  );
};
