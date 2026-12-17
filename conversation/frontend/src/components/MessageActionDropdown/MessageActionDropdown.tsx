import {
  Button,
  ButtonColors,
  ButtonVariants,
  Dropdown,
  IconButton,
  IconButtonProps,
  Tooltip,
  useBreakpoint,
} from '@edifice.io/react';
import { IconOptions } from '@edifice.io/react/icons';
import { RefAttributes } from 'react';
import { useNavigate } from 'react-router-dom';
import { SentToInactiveUsersModal } from '~/components/MessageActionDropdown/modals/SentToInactiveUsersModal';
import { Message } from '~/models';
import { useMessageStore } from '~/store/messageStore';
import { useMessageActionDropdown } from './hooks/useMessageActionDropdown';

export interface MessageActionDropdownProps {
  message: Message;
  appearance?: {
    mainButtonVariant?: ButtonVariants;
    dropdownVariant?: ButtonVariants;
    buttonColor?: ButtonColors;
  };
  actions?: string[];
  className?: string;
}

export function MessageActionDropdown({
  message,
  actions,
  appearance = {
    mainButtonVariant: 'outline',
    dropdownVariant: 'outline',
    buttonColor: 'primary',
  },
  className,
}: MessageActionDropdownProps) {
  const { lg } = useBreakpoint();
  const navigate = useNavigate();

  const inactives = useMessageStore.use.inactives();
  const setInactives = useMessageStore.use.setInactives();

  const handleMessageSent = (
    inactiveUsers: string[],
    inactiveCount: number,
  ) => {
    setInactives(
      inactiveCount > 0
        ? { users: inactiveUsers, total: inactiveCount }
        : undefined,
    );
    if (inactiveCount === 0) {
      navigate(`/inbox`);
    }
  };

  const { actionButtons, dropdownOptions } = useMessageActionDropdown({
    message,
    actions,
    onMessageSent: handleMessageSent,
  });

  const visibleOptions = dropdownOptions.filter(
    (o) => !o.hidden && !actionButtons.some((a) => !a.hidden && a.id === o.id),
  );

  const handleCloseInactiveUsersModal = () => {
    setInactives(undefined);
    navigate(`/inbox`);
  };

  const classNameContainer = `d-flex ${className}`;

  return (
    <div className={classNameContainer}>
      {actionButtons
        .filter((o) => !o.hidden)
        .map((option) => (
          <Tooltip
            key={option.id}
            message={lg ? undefined : option.label}
            placement="top"
          >
            <Button
              color={appearance.buttonColor}
              variant={appearance.mainButtonVariant}
              leftIcon={option.icon}
              onClick={option.action}
              aria-label={option.label}
              disabled={option.disabled}
              isLoading={option.isLoading}
            >
              {lg && option.label}
            </Button>
          </Tooltip>
        ))}
      <Dropdown>
        {(
          triggerProps: JSX.IntrinsicAttributes &
            Omit<IconButtonProps, 'ref'> &
            RefAttributes<HTMLButtonElement>,
        ) => {
          return visibleOptions.length === 0 ? null : (
            <div data-testid="dropdown">
              <IconButton
                {...triggerProps}
                type="button"
                size="sm"
                color={appearance.buttonColor}
                variant={appearance.dropdownVariant}
                data-testid="conversation-message-action-button"
                icon={<IconOptions />}
              />
              <Dropdown.Menu>
                {visibleOptions.flatMap((option, index, array) => {
                  const elements = [
                    <Dropdown.Item
                      key={option.id}
                      icon={option.icon}
                      // Dropdown.Item ignores `disabled` on Enter: drop the action too
                      onClick={option.disabled ? undefined : option.action}
                      disabled={option.disabled}
                      aria-disabled={option.disabled}
                      data-testid={`conversation-message-action-${option.id}`}
                    >
                      {option.label}
                    </Dropdown.Item>,
                  ];

                  // Separator
                  const separatorAfterIds = ['replyall', 'transfer'];
                  if (
                    separatorAfterIds.includes(option.id) &&
                    array
                      .slice(index + 1)
                      .some((o) => !separatorAfterIds.includes(o.id))
                  ) {
                    elements.push(
                      <Dropdown.Separator key={`separator-${option.id}`} />,
                    );
                  }

                  return elements;
                })}
              </Dropdown.Menu>
            </div>
          );
        }}
      </Dropdown>
      {inactives && inactives.total > 0 && (
        <SentToInactiveUsersModal
          onModalClose={handleCloseInactiveUsersModal}
          users={inactives.users}
          total={inactives.total}
        />
      )}
    </div>
  );
}
