import { describe, expect, it } from 'vitest';

import { type UserAccount } from '~/hooks/useUserAccount';
import { render, screen } from '~/mocks/setup';
import { UserAvatar } from './UserAvatar';

/** Picture of the avatar, null when it shows the default silhouette. */
const findPicture = async (account: UserAccount) => {
  render(
    <UserAvatar account={account} userId="u1" size={64} data-testid="avatar" />,
  );
  return (await screen.findByTestId('avatar')).querySelector('img');
};

describe('UserAvatar', () => {
  it('shows the picture of an active account', async () => {
    expect(await findPicture({ status: 'active' })).toHaveAttribute(
      'src',
      expect.stringContaining('u1'),
    );
  });

  it('does not ask for the picture of a deleted account, which may still be cached', async () => {
    expect(await findPicture({ status: 'deleted' })).not.toBeInTheDocument();
  });
});
