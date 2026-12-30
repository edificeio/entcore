import { useDirectory } from '@edifice.io/react';
import Avatar from '@mui/material/Avatar';
import Skeleton from '@mui/material/Skeleton';

import { type UserAccount } from '~/hooks/useUserAccount';

/** Id without picture: the directory answers with the default avatar of the platform. */
const DEFAULT_AVATAR_ID = 'no-avatar';

export interface UserAvatarProps {
  'account': UserAccount;
  'userId'?: string | null;
  /** Width and height, in pixels. */
  'size': number;
  'data-testid'?: string;
}

/** Decorative picture of a person, the default avatar for a deleted account. */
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
  const avatarId = account.status === 'deleted' ? DEFAULT_AVATAR_ID : userId;

  return (
    <Avatar
      // Without id, a silhouette rather than a broken picture
      src={avatarId ? getAvatarURL(avatarId, 'user') : undefined}
      alt=""
      sx={{ width: size, height: size }}
      data-testid={dataTestId}
    />
  );
};
