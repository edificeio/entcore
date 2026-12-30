import { useDirectory } from '@edifice.io/react';
import Avatar from '@mui/material/Avatar';
import Skeleton from '@mui/material/Skeleton';

import { type UserAccount } from '~/hooks/useUserAccount';

export interface UserAvatarProps {
  'account': UserAccount;
  'userId'?: string | null;
  /** Width and height, in pixels. */
  'size': number;
  'data-testid'?: string;
}

/** Decorative picture of a person, the default silhouette for a deleted account. */
export const UserAvatar = ({
  account,
  userId,
  size,
  'data-testid': dataTestId,
}: UserAvatarProps) => {
  const { getAvatarURL } = useDirectory();

  if (account.status === 'loading') {
    return (
      <Skeleton
        variant="circular"
        width={size}
        height={size}
        sx={{ flexShrink: 0 }}
        data-testid="reports-user-avatar-skeleton"
      />
    );
  }

  // The former picture of a deleted account may still be cached: do not ask for it
  const hasPicture = !!userId && account.status !== 'deleted';

  return (
    <Avatar
      src={hasPicture ? getAvatarURL(userId, 'user') : undefined}
      alt=""
      sx={{ width: size, height: size }}
      data-testid={dataTestId}
    />
  );
};
