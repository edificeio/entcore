import { HttpResponse, http } from 'msw';
import { server } from '~/mocks/server';
import { queryClient } from '~/providers';
import { fireEvent, render, screen, within } from '~/mocks/setup';
import { WIDGETS_ORDER_URL } from '~/services';
import { Root } from './index';

/**
 * Isolates the CRNA homepage layout from the real PageLayout and homepage
 * containers. The display rule of its widgets is the real one
 * (`useHomepageWidgets`), fed by mocked widget preferences.
 */
const mocks = vi.hoisted(() => ({
  useBreakpoint: vi.fn(),
  useWidgetPreferences: vi.fn(),
  isOverlayOpen: false,
  updateOverlayOpen: vi.fn(),
}));

vi.mock('@edifice.io/react', async () => {
  const actual =
    await vi.importActual<typeof import('@edifice.io/react')>(
      '@edifice.io/react',
    );

  const PageLayoutMock = ({ children }: { children: React.ReactNode }) => (
    <div data-testid="page-layout">{children}</div>
  );
  PageLayoutMock.Header = ({
    onNotificationsClick,
  }: {
    onNotificationsClick?: () => void;
  }) => (
    <div data-testid="page-header">
      <button onClick={onNotificationsClick}>Notifications</button>
    </div>
  );
  PageLayoutMock.SidebarLeft = ({
    children,
  }: {
    children: React.ReactNode;
  }) => <div data-testid="sidebar-left">{children}</div>;
  PageLayoutMock.Content = ({ children }: { children: React.ReactNode }) => (
    <div data-testid="content">{children}</div>
  );
  PageLayoutMock.SidebarRight = ({
    children,
  }: {
    children: React.ReactNode;
  }) => <div data-testid="sidebar-right">{children}</div>;
  PageLayoutMock.Overlay = ({ children }: { children: React.ReactNode }) => (
    <div data-testid="overlay">{children}</div>
  );

  return {
    ...actual,
    // Real Masonry measures the DOM: Root only needs it to render its children
    Masonry: Object.assign(
      ({ children }: { children: React.ReactNode }) => (
        <div data-testid="masonry">{children}</div>
      ),
      {
        Item: ({
          children,
          span,
        }: {
          children: React.ReactNode;
          span?: number;
        }) => <div data-span={span}>{children}</div>,
      },
    ),
    useBreakpoint: mocks.useBreakpoint,
    useEdificeClient: () => ({ init: true }),
    useOverlay: () => ({
      isOverlayOpen: mocks.isOverlayOpen,
      updateOverlayOpen: mocks.updateOverlayOpen,
    }),
    PageLayout: PageLayoutMock,
    EdificeClientProvider: ({ children }: { children: React.ReactNode }) => (
      <>{children}</>
    ),
  };
});

vi.mock('@edifice.io/react/homepage', () => ({
  AvantagesContainer: () => <div data-testid="avantages-container" />,
  CarnetDeBordContainer: () => <div data-testid="carnet-de-bord-container" />,
  FavoritesContainer: () => <div data-testid="favorites-container" />,
  LastInfosContainer: () => <div data-testid="last-infos-container" />,
  MediacentreContainer: ({ views }: { views?: string[] }) => (
    <div data-testid="mediacentre-container" data-views={views?.join(',')} />
  ),
  MessageFlashHistoryContainer: () => (
    <div data-testid="message-flash-history-container" />
  ),
  MessageFlashListContainer: () => (
    <div data-testid="message-flash-list-container" />
  ),
  NotificationListContainer: () => (
    <div data-testid="notification-list-container" />
  ),
  SchoolSpaceContainer: () => <div data-testid="school-space-container" />,
  ToolsContainer: ({ officeProvider }: { officeProvider?: string }) => (
    <div data-testid="tools-container" data-office-provider={officeProvider} />
  ),
  UsefulLinksContainer: () => <div data-testid="useful-links-container" />,
  UserSpaceContainer: ({
    actions,
    children,
    onCustomizeWidgetsClick,
  }: {
    actions?: React.ReactNode;
    children: React.ReactNode;
    onCustomizeWidgetsClick?: () => void;
  }) => (
    <div data-testid="user-space-container">
      {onCustomizeWidgetsClick && (
        <button onClick={onCustomizeWidgetsClick}>
          Personnaliser mes widgets
        </button>
      )}
      {actions}
      {children}
    </div>
  ),
  // Listed by the widget registry of the main homepage
  AgendaContainer: () => null,
  AlloRegionContainer: () => null,
  BriefMeContainer: () => null,
  CantineContainer: () => null,
  CommunitiesContainer: () => <div data-testid="communities-container" />,
  EdumalinContainer: () => null,
  GenerationHdfContainer: () => null,
  QwantContainer: () => null,
  RssContainer: () => <div data-testid="rss-container" />,
  ScreenTimeContainer: () => null,
  Stop3018Container: () => <div data-testid="stop-3018-container" />,
  UniversalisContainer: () => null,
}));

vi.mock(
  '~/components/WidgetsPersonalizationPanel/WidgetsPersonalizationPanelContainer',
  () => ({
    WidgetsPersonalizationPanelContainer: ({
      onClose,
      fallbackOrder,
    }: {
      onClose: () => void;
      fallbackOrder?: { name: string }[];
    }) => (
      <div
        data-testid="widgets-personalization-panel"
        data-order={fallbackOrder?.map(({ name }) => name).join(',')}
      >
        <button onClick={onClose}>Fermer le volet widgets</button>
      </div>
    ),
  }),
);

vi.mock('~/hooks/useWidgetPreferences', () => ({
  useWidgetPreferences: mocks.useWidgetPreferences,
}));

const setPreferences = ({
  deployed,
  hidden = [],
  workflows = [],
}: {
  deployed: string[];
  hidden?: string[];
  workflows?: string[];
}) =>
  mocks.useWidgetPreferences.mockReturnValue({
    widgets: deployed.map((name) => ({ name })),
    profiles: ['Student'],
    workflows,
    isVisible: (name: string) => !hidden.includes(name),
    isLocked: () => false,
  });

beforeEach(() => {
  // The order is cached for good: each test reads the file again
  queryClient.clear();
  // No order deployed for the hostname: the CRNA one applies
  server.use(
    http.get(WIDGETS_ORDER_URL, () => new HttpResponse(null, { status: 404 })),
  );
  mocks.isOverlayOpen = false;
  // Like the real overlay state, read again by the next render
  mocks.updateOverlayOpen.mockImplementation((open: boolean) => {
    mocks.isOverlayOpen = open;
  });
  mocks.useBreakpoint.mockReturnValue({ md: true, lg: true });
  setPreferences({
    deployed: [
      'mediacentre-widget',
      'avantages-widget',
      'carnet-de-bord',
      'bookmark-widget',
    ],
  });
});

describe('CRNA Root - widgets', () => {
  it('displays the CRNA widgets deployed for the user', async () => {
    render(<Root />);

    const masonry = screen.getByTestId('masonry');
    expect(
      await within(masonry).findByTestId('mediacentre-container'),
    ).toBeInTheDocument();
    expect(
      within(masonry).getByTestId('avantages-container'),
    ).toBeInTheDocument();
    expect(
      within(masonry).getByTestId('carnet-de-bord-container'),
    ).toBeInTheDocument();
    expect(
      within(masonry).getByTestId('useful-links-container'),
    ).toBeInTheDocument();
  });

  it('leaves out the widgets not deployed or hidden by the user', async () => {
    setPreferences({
      deployed: ['avantages-widget', 'bookmark-widget', 'agenda-widget'],
      hidden: ['bookmark-widget'],
    });

    render(<Root />);

    const masonry = screen.getByTestId('masonry');
    expect(
      await within(masonry).findByTestId('avantages-container'),
    ).toBeInTheDocument();
    expect(
      within(masonry).queryByTestId('mediacentre-container'),
    ).not.toBeInTheDocument();
    expect(
      within(masonry).queryByTestId('carnet-de-bord-container'),
    ).not.toBeInTheDocument();
    expect(
      within(masonry).queryByTestId('useful-links-container'),
    ).not.toBeInTheDocument();
  });

  it('gives the CRNA settings to the framework widgets', async () => {
    render(<Root />);

    expect(await screen.findByTestId('mediacentre-container')).toHaveAttribute(
      'data-views',
      'favorites,pins,orientation',
    );
    expect(screen.getByTestId('tools-container')).toHaveAttribute(
      'data-office-provider',
      'nextcloud',
    );
  });
});

describe('CRNA Root - order', () => {
  it('starts with the communities on the full width', async () => {
    setPreferences({
      deployed: ['mediacentre-widget', 'communities-widget'],
      workflows: ['community.access'],
    });

    render(<Root />);

    const communities = await screen.findByTestId('communities-container');
    expect(communities.parentElement).toHaveAttribute('data-span', '2');
    expect(
      communities.compareDocumentPosition(
        screen.getByTestId('mediacentre-container'),
      ) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('leaves the communities out without the right of the application', async () => {
    setPreferences({
      deployed: ['mediacentre-widget', 'communities-widget'],
    });

    render(<Root />);

    await screen.findByTestId('mediacentre-container');
    expect(
      screen.queryByTestId('communities-container'),
    ).not.toBeInTheDocument();
  });

  it('ends its own order with the 3018 and RSS widgets', async () => {
    setPreferences({
      deployed: [
        'rss-widget',
        'stop-3018-widget',
        'avantages-widget',
        'mediacentre-widget',
      ],
    });

    render(<Root />);

    const masonry = screen.getByTestId('masonry');
    await within(masonry).findByTestId('rss-container');
    expect(
      [...masonry.querySelectorAll('[data-testid]')].map((element) =>
        element.getAttribute('data-testid'),
      ),
    ).toEqual([
      'mediacentre-container',
      'avantages-container',
      'stop-3018-container',
      'rss-container',
    ]);
  });

  it('follows the order deployed for its hostname', async () => {
    server.use(
      http.get(WIDGETS_ORDER_URL, () =>
        HttpResponse.json({
          default: [{ name: 'mediacentre-widget' }],
          [window.location.hostname]: [
            { name: 'stop-3018-widget' },
            { name: 'avantages-widget' },
          ],
        }),
      ),
    );
    setPreferences({
      deployed: ['mediacentre-widget', 'avantages-widget', 'stop-3018-widget'],
    });

    render(<Root />);

    const masonry = screen.getByTestId('masonry');
    await within(masonry).findByTestId('stop-3018-container');
    expect(
      [...masonry.querySelectorAll('[data-testid]')].map((element) =>
        element.getAttribute('data-testid'),
      ),
    ).toEqual(['stop-3018-container', 'avantages-container']);
  });
});

describe('CRNA Root - layout', () => {
  it('shows the school space and the last news in the left sidebar from md', () => {
    render(<Root />);

    const sidebarLeft = screen.getByTestId('sidebar-left');
    expect(
      within(sidebarLeft).getByTestId('school-space-container'),
    ).toBeInTheDocument();
    expect(
      within(sidebarLeft).getByTestId('last-infos-container'),
    ).toBeInTheDocument();
  });

  it('moves them into the content below md', () => {
    mocks.useBreakpoint.mockReturnValue({ md: false, lg: false });

    render(<Root />);

    expect(screen.queryByTestId('sidebar-left')).not.toBeInTheDocument();
    const content = screen.getByTestId('content');
    expect(
      within(content).getByTestId('school-space-container'),
    ).toBeInTheDocument();
    expect(
      within(content).getByTestId('last-infos-container'),
    ).toBeInTheDocument();
  });

  it('shows the flash messages history as an icon button named by its label', () => {
    render(<Root />);

    expect(
      screen.getByRole('button', { name: 'Historique des messages flash' }),
    ).toHaveAttribute('data-testid', 'flash-history-button');
  });

  it('opens the flash messages history in the overlay', () => {
    render(<Root />);

    fireEvent.click(screen.getByTestId('flash-history-button'));

    expect(mocks.updateOverlayOpen).toHaveBeenCalledWith(true);
    expect(
      within(screen.getByTestId('overlay')).getByTestId(
        'message-flash-history-container',
      ),
    ).toBeInTheDocument();
  });

  it('shows the notifications in the right sidebar on desktop', () => {
    render(<Root />);

    fireEvent.click(screen.getByText('Notifications'));

    expect(
      within(screen.getByTestId('sidebar-right')).getByTestId(
        'notification-list-container',
      ),
    ).toBeInTheDocument();
  });
});

describe('CRNA Root - widgets personalization panel', () => {
  it('opens in the overlay with the widgets of the CRNA homepage', () => {
    render(<Root />);

    fireEvent.click(screen.getByText('Personnaliser mes widgets'));

    expect(mocks.updateOverlayOpen).toHaveBeenCalledWith(true);
    expect(
      within(screen.getByTestId('overlay')).getByTestId(
        'widgets-personalization-panel',
      ),
    ).toHaveAttribute(
      'data-order',
      'communities-widget,mediacentre-widget,avantages-widget,carnet-de-bord,bookmark-widget,stop-3018-widget,rss-widget',
    );
  });

  it('closes the overlay when it requests to close', () => {
    render(<Root />);
    fireEvent.click(screen.getByText('Personnaliser mes widgets'));

    fireEvent.click(screen.getByText('Fermer le volet widgets'));

    expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(false);
  });

  it('gives way to the notifications, one panel at a time', () => {
    render(<Root />);
    fireEvent.click(screen.getByText('Personnaliser mes widgets'));

    fireEvent.click(screen.getByText('Notifications'));

    expect(
      screen.queryByTestId('widgets-personalization-panel'),
    ).not.toBeInTheDocument();
    expect(
      within(screen.getByTestId('sidebar-right')).getByTestId(
        'notification-list-container',
      ),
    ).toBeInTheDocument();
  });

  it('gives way to the flash messages history', () => {
    render(<Root />);
    fireEvent.click(screen.getByText('Personnaliser mes widgets'));

    fireEvent.click(screen.getByTestId('flash-history-button'));

    expect(
      screen.queryByTestId('widgets-personalization-panel'),
    ).not.toBeInTheDocument();
    expect(
      screen.getByTestId('message-flash-history-container'),
    ).toBeInTheDocument();
  });
});
