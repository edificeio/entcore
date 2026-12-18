import { useBreakpoint, useOverlay, useUser } from '@edifice.io/react';
import { useEffect, useState } from 'react';

/**
 * localStorage key holding the notifications panel choice, per user:
 * `{ [userId]: boolean }`. A user without an entry hasn't chosen yet and gets
 * the default state; users sharing a device don't override each other.
 */
const NOTIFICATIONS_OPEN_KEY = 'timeline:notificationsOpen';

type NotificationsOpenByUser = Record<string, boolean>;

const readNotificationsOpenByUser = (): NotificationsOpenByUser => {
  try {
    const parsed = JSON.parse(
      localStorage.getItem(NOTIFICATIONS_OPEN_KEY) ?? '{}',
    );
    // Legacy format was a plain 'true' / 'false' string shared by all users:
    // it can't be attributed to anyone, so it is ignored.
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? parsed
      : {};
  } catch {
    return {};
  }
};

/** The user's stored choice, or `undefined` if they haven't chosen yet. */
const readNotificationsChoice = (userId?: string) => {
  if (!userId) return undefined;
  const choice = readNotificationsOpenByUser()[userId];
  return typeof choice === 'boolean' ? choice : undefined;
};

const writeNotificationsChoice = (userId: string, isOpen: boolean) => {
  const openByUser = readNotificationsOpenByUser();
  openByUser[userId] = isOpen;
  try {
    localStorage.setItem(NOTIFICATIONS_OPEN_KEY, JSON.stringify(openByUser));
  } catch {
    // Storage unavailable (private mode, quota): choice is just not persisted
  }
};

export const useNotificationsLayout = ({
  isWidgetsPanelOpen,
}: {
  isWidgetsPanelOpen: boolean;
}) => {
  const { user } = useUser();
  const userId = user?.userId;
  const [isSidebarOpen, setIsSidebarOpen] = useState(false);
  // `undefined` while the user hasn't opened or closed the panel themselves
  const [openChoice, setOpenChoice] = useState(() =>
    readNotificationsChoice(userId),
  );
  // The session may not be loaded on first render: restore the stored choice
  // as soon as the user is known (state adjusted during render).
  const [restoredForUserId, setRestoredForUserId] = useState(userId);
  if (restoredForUserId !== userId) {
    setRestoredForUserId(userId);
    setOpenChoice(readNotificationsChoice(userId));
  }
  const { md, sm } = useBreakpoint();
  const { updateOverlayOpen } = useOverlay();
  // Open by default on desktop only: below 'md' the panel is shown in the
  // overlay and would cover the whole page.
  const isNotificationsOpen = openChoice ?? md;

  // User actions: the choice is persisted and overrides the default
  const chooseNotificationsOpen = (isOpen: boolean) => {
    setOpenChoice(isOpen);
    if (userId) writeNotificationsChoice(userId, isOpen);
  };

  const toggleNotifications = () => {
    chooseNotificationsOpen(!isNotificationsOpen);
  };

  const closeNotifications = () => {
    chooseNotificationsOpen(false);
  };

  // Layout constraint (e.g. the overlay slot is needed for another panel):
  // hides the panel for this page view without recording a choice
  const hideNotifications = () => {
    setOpenChoice(false);
  };

  // Single source of truth for the overlay: it is open for the widgets panel
  // (any breakpoint) or for notifications on small screens. Close sidebar or
  // overlay when resizing window to avoid inappropriate display.
  useEffect(() => {
    if (md) {
      updateOverlayOpen(isWidgetsPanelOpen);
      setIsSidebarOpen(isNotificationsOpen);
    } else if (sm) {
      updateOverlayOpen(isNotificationsOpen || isWidgetsPanelOpen);
      setIsSidebarOpen(false);
    }
  }, [md, sm, isNotificationsOpen, isWidgetsPanelOpen, updateOverlayOpen]);

  return {
    isSidebarOpen,
    toggleNotifications,
    closeNotifications,
    hideNotifications,
  };
};
