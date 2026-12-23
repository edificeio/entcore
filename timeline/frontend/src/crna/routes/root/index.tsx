import {
  IconButton,
  LoadingScreen,
  Masonry,
  PageLayout,
  Tooltip,
  useBreakpoint,
  useEdificeClient,
  useOverlay,
} from '@edifice.io/react';
import {
  FavoritesContainer,
  LastInfosContainer,
  MediacentreContainer,
  MessageFlashHistoryContainer,
  MessageFlashListContainer,
  NotificationListContainer,
  SchoolSpaceContainer,
  ToolsContainer,
  UserSpaceContainer,
} from '@edifice.io/react/homepage';
import { IconClock } from '@edifice.io/react/icons';
import { ComponentType, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import styles from './Root.module.css';
import { WidgetErrorBoundary } from '~/components/WidgetErrorBoundary';
import { WidgetsPersonalizationPanelContainer } from '~/components/WidgetsPersonalizationPanel/WidgetsPersonalizationPanelContainer';
import { useHomepageWidgets } from '~/hooks/useHomepageWidgets';
import { WidgetOrderEntry } from '~/services';

/** Only one panel at a time: opening one replaces the other. */
type OverlayPanel = 'flash-history' | 'notifications' | 'widgets' | null;

/**
 * Widgets of the CRNA homepage when `assets/widgets/widgets-order.json` has
 * no order for its hostname (the `default` one of the file belongs to the
 * main homepage and is ignored here). Whether each one is displayed follows
 * the rules of the main homepage (`useHomepageWidgets`): deployed for the
 * user, right of its application, locked by an admin or not hidden by the user.
 */
export const CRNA_WIDGETS: WidgetOrderEntry[] = [
  {
    name: 'communities-widget',
    fullWidth: true,
    defaultVisibleFor: ['Teacher', 'Student'],
  },
  { name: 'mediacentre-widget' },
  { name: 'avantages-widget' },
  { name: 'carnet-de-bord' },
  { name: 'bookmark-widget' },
  { name: 'stop-3018-widget' },
  { name: 'rss-widget' },
];

/** Settings of the CRNA homepage for some widgets, the others render as is. */
const CRNA_WIDGET_COMPONENTS: Record<string, ComponentType> = {
  'mediacentre-widget': () => (
    <MediacentreContainer views={['favorites', 'pins', 'orientation']} />
  ),
};

/** Check old format URL and redirect if needed */
export const loader = async () => {
  return null;
};

export const Root = () => {
  const { init } = useEdificeClient();
  const { displayed } = useHomepageWidgets({ fallbackOrder: CRNA_WIDGETS });
  const { isOverlayOpen, updateOverlayOpen } = useOverlay();
  const [activePanel, setActivePanel] = useState<OverlayPanel>(null);
  const { t } = useTranslation('timeline');
  const historyLabel = t(
    'homepage.crna.widget.welcome.history',
    'Historique des messages flash',
  );
  const { md, lg } = useBreakpoint();
  const columns = lg ? 2 : 1;
  // Same favorites and quick creation grid as the timeline/frontend homepage
  const userSpaceColumns = md ? 2 : 1;
  // Below `md` (768px), PageLayout stacks into a single column — drop the
  // SidebarLeft split and reflow everything into Content in the requested
  // order instead of the default breadcrumb → sidebarLeft → content order.
  const isMobile = !md;

  const isNotificationsOpen = activePanel === 'notifications';
  // On desktop, notifications live in the SidebarRight (grid column) instead
  // of the slide-in overlay, so they don't need `overlayOpen` to be true.
  const isSidebarOpen = isNotificationsOpen && lg;

  const openHistory = () => {
    setActivePanel('flash-history');
    updateOverlayOpen(true);
  };
  const openNotifications = () => {
    setActivePanel('notifications');
    updateOverlayOpen(!lg);
  };
  const openWidgetsPanel = () => {
    setActivePanel('widgets');
    updateOverlayOpen(true);
  };
  // Closing the overlay resets the active panel (see the effect below)
  const closeHistory = () => updateOverlayOpen(false);
  const closeWidgetsPanel = () => updateOverlayOpen(false);
  const closeNotifications = () => {
    setActivePanel(null);
    updateOverlayOpen(false);
  };
  const toggleNotifications = () =>
    isNotificationsOpen ? closeNotifications() : openNotifications();

  useEffect(() => {
    if (isOverlayOpen) return;
    // Switching from overlay to SidebarRight closes the overlay without
    // actually dismissing the notifications panel — keep it active.
    if (activePanel === 'notifications' && lg) return;
    setActivePanel(null);
  }, [isOverlayOpen, activePanel, lg]);

  // Keep the shared overlay state in sync when resizing while notifications
  // are open, so it opens/closes the slide-in panel as the layout switches
  // between SidebarRight (desktop) and Overlay (mobile/tablet).
  useEffect(() => {
    if (activePanel === 'notifications') updateOverlayOpen(!lg);
  }, [lg, activePanel, updateOverlayOpen]);

  if (!init) return <LoadingScreen position={false} />;

  return (
    <PageLayout
      className={styles.layout}
      variant="fullpage"
      scrollMode="columns"
      noPadding={{ sidebarRight: true }}
    >
      <PageLayout.Header onNotificationsClick={toggleNotifications} />
      {!isMobile && (
        <PageLayout.SidebarLeft className="d-grid align-content-start bg-white py-16 gap-16">
          <SchoolSpaceContainer />

          <WidgetErrorBoundary>
            <LastInfosContainer />
          </WidgetErrorBoundary>
        </PageLayout.SidebarLeft>
      )}
      <PageLayout.Content className="d-grid align-content-start py-16 gap-16">
        <MessageFlashListContainer />

        <WidgetErrorBoundary>
          <UserSpaceContainer
            onCustomizeWidgetsClick={openWidgetsPanel}
            actions={
              // Icon only, like the customize button next to it
              <Tooltip message={historyLabel} placement="top">
                <IconButton
                  icon={<IconClock />}
                  variant="ghost"
                  color="tertiary"
                  aria-label={historyLabel}
                  onClick={openHistory}
                  data-testid="flash-history-button"
                />
              </Tooltip>
            }
          >
            <div
              className="d-grid gap-16"
              style={{
                gridTemplateColumns: `repeat(${userSpaceColumns}, minmax(0, 1fr))`,
              }}
            >
              <FavoritesContainer />
              <ToolsContainer officeProvider="nextcloud" />
            </div>
          </UserSpaceContainer>
        </WidgetErrorBoundary>

        {isMobile && (
          <>
            <SchoolSpaceContainer />

            <WidgetErrorBoundary>
              <LastInfosContainer />
            </WidgetErrorBoundary>
          </>
        )}

        <Masonry columns={columns} gap="16">
          {displayed.map(({ name, fullWidth, Component }) => {
            const Widget = CRNA_WIDGET_COMPONENTS[name] ?? Component;
            return (
              <Masonry.Item key={name} span={fullWidth ? columns : 1}>
                <WidgetErrorBoundary>
                  <Widget />
                </WidgetErrorBoundary>
              </Masonry.Item>
            );
          })}
        </Masonry>
      </PageLayout.Content>
      <PageLayout.Overlay
        backdrop
        closeButton={false}
        onClose={
          isNotificationsOpen
            ? closeNotifications
            : activePanel === 'widgets'
              ? closeWidgetsPanel
              : undefined
        }
      >
        {activePanel === 'flash-history' && (
          <MessageFlashHistoryContainer onClose={closeHistory} />
        )}
        {activePanel === 'widgets' && (
          <WidgetsPersonalizationPanelContainer
            onClose={closeWidgetsPanel}
            fallbackOrder={CRNA_WIDGETS}
          />
        )}
        {isNotificationsOpen && !isSidebarOpen && (
          <NotificationListContainer
            onCloseNotifications={closeNotifications}
          />
        )}
      </PageLayout.Overlay>

      {isSidebarOpen && (
        <PageLayout.SidebarRight>
          <NotificationListContainer
            onCloseNotifications={closeNotifications}
          />
        </PageLayout.SidebarRight>
      )}
    </PageLayout>
  );
};

export default Root;
