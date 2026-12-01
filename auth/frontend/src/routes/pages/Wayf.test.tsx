import { fireEvent } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '~/mocks/setup';
import { WayfPage } from './Wayf';

vi.mock('~/hooks/useWayfConfig', () => ({
  useWayfConfig: () => ({
    providers: [
      {
        i18n: 'wayf.student',
        color: 'student',
        icon: 'student',
        children: [
          {
            i18n: 'wayf.student.ecole',
            color: 'student',
            children: [
              {
                i18n: 'wayf.student.school.local',
                color: 'student',
                acs: '/auth/login',
              },
            ],
          },
        ],
      },
    ],
  }),
}));

describe('WayfPage icon inheritance', () => {
  it('keeps the root icon on third level buttons', async () => {
    render(<WayfPage />);

    fireEvent.click(await screen.findByTestId('wayf-button-student'));
    fireEvent.click(await screen.findByTestId('wayf-button-ecole'));

    const thirdLevelButton = await screen.findByTestId('wayf-button-local');
    expect(
      thirdLevelButton.querySelector('.wayf-provider-btn__icon-wrap svg'),
    ).toBeInTheDocument();
  });
});
