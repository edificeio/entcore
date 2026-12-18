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
  // Derived, not synced by an effect: a stale value would show the sidebar for
  // one frame when the stored choice is restored on the same render as init.
  const isSidebarOpen = md && isNotificationsOpen;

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
  // hides the panel for this page view without recording a choice. Without a
  // choice it is already closed below 'md', and keeping `undefined` preserves
  // the desktop default if the window is widened afterwards.
  const hideNotifications = () => {
    setOpenChoice((choice) => (choice === undefined ? choice : false));
  };

  // Single source of truth for the overlay: it is open for the widgets panel
  // (any breakpoint) or for notifications on small screens. Close the overlay
  // when resizing window to avoid inappropriate display.
  useEffect(() => {
    if (md) {
      updateOverlayOpen(isWidgetsPanelOpen);
    } else if (sm) {
      updateOverlayOpen(isNotificationsOpen || isWidgetsPanelOpen);
    }
  }, [md, sm, isNotificationsOpen, isWidgetsPanelOpen, updateOverlayOpen]);

  return {
    isSidebarOpen,
    toggleNotifications,
    closeNotifications,
    hideNotifications,
  };
};
