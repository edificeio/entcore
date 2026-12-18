import { fireEvent, render, screen, waitFor, within } from '~/mocks/setup';
import { Root } from './index';

/**
 * Mock window.matchMedia used in useBreakpoint hook, and isolate Root's
 * layout logic from the real PageLayout / homepage containers implementation.
 */
const deployedWidgets = [
  'carnet-de-bord',
  'communities-widget',
  'agenda-widget',
  'bookmark-widget',
  'briefme-widget',
  'qwant',
  'universalis-widget',
  'mediacentre-widget',
  'cursus-widget',
  'cantine-widget',
  'edumalin-widget',
  'screen-time-widget',
  'stop-3018-widget',
  'allo-region-widget',
  'rss-widget',
].map((name) => ({ name }));

const mocks = vi.hoisted(() => ({
  useBreakpoint: vi.fn(),
  updateOverlayOpen: vi.fn(),
  useWidgetPreferences: vi.fn(),
  useUser: vi.fn(() => ({ user: { userId: 'user-1' } })),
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
  PageLayoutMock.HelpZone = () => <div data-testid="help-zone" />;

  // Real Masonry measures the DOM: Root only needs it to render its children
  const MasonryMock = Object.assign(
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
  );

  return {
    ...actual,
    Masonry: MasonryMock,
    useBreakpoint: mocks.useBreakpoint,
    useEdificeClient: () => ({ init: true }),
    useUser: mocks.useUser,
    useOverlay: () => ({ updateOverlayOpen: mocks.updateOverlayOpen }),
    PageLayout: PageLayoutMock,
    // Root doesn't exercise session bootstrap directly (useEdificeClient is
    // already mocked above) — stub the provider itself too so mounting it
    // via `~/providers` doesn't require a real session.
    EdificeClientProvider: ({ children }: { children: React.ReactNode }) => (
      <>{children}</>
    ),
  };
});

vi.mock('~/hooks/useWidgetPreferences', () => ({
  useWidgetPreferences: mocks.useWidgetPreferences,
}));

vi.mock('@edifice.io/react/homepage', () => ({
  MessageFlashListContainer: () => (
    <div data-testid="message-flash-list-container" />
  ),
  AgendaContainer: () => <div data-testid="agenda-container" />,
  FavoritesContainer: () => <div data-testid="favorites-container" />,
  ToolsContainer: () => <div data-testid="tools-container" />,
  LastInfosContainer: () => <div data-testid="last-infos-container" />,
  NotificationListContainer: () => (
    <div data-testid="notification-list-container" />
  ),
  SchoolSpaceContainer: () => <div data-testid="school-space-container" />,
  CommunitiesContainer: () => <div data-testid="communities-container" />,
  UsefulLinksContainer: () => <div data-testid="useful-links-container" />,
  AlloRegionContainer: () => <div data-testid="allo-region-container" />,
  AvantagesContainer: () => <div data-testid="avantages-container" />,
  BriefMeContainer: () => <div data-testid="briefme-container" />,
  QwantContainer: () => <div data-testid="qwant-container" />,
  UniversalisContainer: () => <div data-testid="universalis-container" />,
  MediacentreContainer: () => <div data-testid="mediacentre-container" />,
  CarnetDeBordContainer: () => <div data-testid="carnet-de-bord-container" />,
  GenerationHdfContainer: () => <div data-testid="generation-hdf-container" />,
  CantineContainer: () => <div data-testid="cantine-container" />,
  EdumalinContainer: () => <div data-testid="edumalin-container" />,
  ScreenTimeContainer: () => <div data-testid="screen-time-container" />,
  Stop3018Container: () => <div data-testid="stop-3018-container" />,
  RssContainer: () => <div data-testid="rss-container" />,
  UserSpaceContainer: ({
    children,
    onCustomizeWidgetsClick,
  }: {
    children: React.ReactNode;
    onCustomizeWidgetsClick?: () => void;
  }) => (
    <div data-testid="user-space-container">
      {onCustomizeWidgetsClick && (
        <button onClick={onCustomizeWidgetsClick}>
          Personnaliser mes widgets
        </button>
      )}
      {children}
    </div>
  ),
}));

vi.mock('~/components/BetaSwitch/BetaSwitchContainer', () => ({
  BetaSwitchContainer: () => <div data-testid="beta-switch-container" />,
}));

vi.mock(
  '~/components/WidgetsPersonalizationPanel/WidgetsPersonalizationPanelContainer',
  () => ({
    WidgetsPersonalizationPanelContainer: ({
      onClose,
    }: {
      onClose: () => void;
    }) => (
      <div data-testid="widgets-personalization-panel">
        <button onClick={onClose}>Fermer le volet widgets</button>
      </div>
    ),
  }),
);

const preferences = (overrides: Record<string, unknown> = {}) => ({
  widgets: deployedWidgets,
  // Rights of the applications behind `communities-widget` and
  // `allo-region-widget`
  workflows: ['community.access', 'alloregion.access'],
  isVisible: () => true,
  isLocked: () => false,
  ...overrides,
});

beforeEach(() => {
  mocks.useWidgetPreferences.mockReturnValue(preferences());
});

describe('Root - MessageFlashListContainer responsive placement', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('renders MessageFlashListContainer in the left sidebar on small/responsive screens (sm, not md)', () => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: false });

    render(<Root />);

    const sidebarLeft = screen.getByTestId('sidebar-left');
    const content = screen.getByTestId('content');

    expect(
      within(sidebarLeft).getByTestId('message-flash-list-container'),
    ).toBeInTheDocument();
    expect(
      within(content).queryByTestId('message-flash-list-container'),
    ).not.toBeInTheDocument();
  });

  it('renders MessageFlashListContainer in the main content on desktop screens (md)', () => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });

    render(<Root />);

    const sidebarLeft = screen.getByTestId('sidebar-left');
    const content = screen.getByTestId('content');

    expect(
      within(content).getByTestId('message-flash-list-container'),
    ).toBeInTheDocument();
    expect(
      within(sidebarLeft).queryByTestId('message-flash-list-container'),
    ).not.toBeInTheDocument();
  });
});

describe('Root - notifications panel default state', () => {
  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
  });

  it('opens the notifications sidebar by default on desktop', () => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });

    render(<Root />);

    expect(screen.getByTestId('sidebar-right')).toBeInTheDocument();
  });

  it('keeps notifications closed by default on mobile', () => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: false });

    render(<Root />);

    expect(screen.queryByTestId('sidebar-right')).not.toBeInTheDocument();
    expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(false);
  });

  it("keeps the notifications sidebar closed on desktop when it is the user's choice", () => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });
    localStorage.setItem(
      'timeline:notificationsOpen',
      JSON.stringify({ 'user-1': false }),
    );

    render(<Root />);

    expect(screen.queryByTestId('sidebar-right')).not.toBeInTheDocument();
  });
});

describe('Root - widgets personalization panel / notifications mutual exclusion', () => {
  beforeEach(() => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it('opens the widgets panel and hides notifications when the trigger is clicked', () => {
    render(<Root />);

    fireEvent.click(
      screen.getByRole('button', { name: 'Personnaliser mes widgets' }),
    );

    const overlay = screen.getByTestId('overlay');
    expect(
      within(overlay).getByTestId('widgets-personalization-panel'),
    ).toBeInTheDocument();
    expect(
      within(overlay).queryByTestId('notification-list-container'),
    ).not.toBeInTheDocument();
    expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(true);
  });

  it('opens the widgets panel over the notifications sidebar in one click on desktop', () => {
    // Regression: the sidebar closing used to reset the overlay to closed, so
    // a second click was needed to actually show the widgets panel.
    localStorage.setItem(
      'timeline:notificationsOpen',
      JSON.stringify({ 'user-1': true }),
    );
    render(<Root />);
    expect(screen.getByTestId('sidebar-right')).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole('button', { name: 'Personnaliser mes widgets' }),
    );

    // The notifications sidebar stays open under the overlay
    expect(screen.getByTestId('sidebar-right')).toBeInTheDocument();
    expect(
      within(screen.getByTestId('overlay')).getByTestId(
        'widgets-personalization-panel',
      ),
    ).toBeInTheDocument();
    expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(true);
    localStorage.removeItem('timeline:notificationsOpen');
  });

  it('closes the widgets panel and falls back to notifications when it requests to close (below md)', async () => {
    // Below 'md' notifications share the overlay slot with the widgets panel
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: false });
    render(<Root />);
    fireEvent.click(
      screen.getByRole('button', { name: 'Personnaliser mes widgets' }),
    );

    fireEvent.click(
      screen.getByRole('button', { name: 'Fermer le volet widgets' }),
    );

    // The panel stays mounted during the overlay slide-out, then unmounts
    expect(
      screen.getByTestId('widgets-personalization-panel'),
    ).toBeInTheDocument();
    expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(false);
    const overlay = screen.getByTestId('overlay');
    await waitFor(() =>
      expect(
        within(overlay).queryByTestId('widgets-personalization-panel'),
      ).not.toBeInTheDocument(),
    );
    expect(
      within(overlay).getByTestId('notification-list-container'),
    ).toBeInTheDocument();
  });

  it('closes the widgets panel when notifications are toggled open while it is showing', () => {
    // Notifications only share the overlay with the widgets panel below the
    // 'md' breakpoint — on desktop they open in the right sidebar instead.
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: false });
    render(<Root />);
    fireEvent.click(
      screen.getByRole('button', { name: 'Personnaliser mes widgets' }),
    );
    expect(
      screen.getByTestId('widgets-personalization-panel'),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Notifications' }));

    const overlay = screen.getByTestId('overlay');
    expect(
      within(overlay).queryByTestId('widgets-personalization-panel'),
    ).not.toBeInTheDocument();
    expect(
      within(overlay).getByTestId('notification-list-container'),
    ).toBeInTheDocument();
  });
});

describe('Root - widgets', () => {
  beforeEach(() => {
    mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  const renderedWidgetIds = () =>
    within(screen.getByTestId('masonry'))
      .getAllByTestId(/-container$/)
      .map((el) => el.dataset.testid);

  it('renders the widgets in the configured order', () => {
    render(<Root />);

    expect(renderedWidgetIds()).toEqual([
      'communities-container',
      'carnet-de-bord-container',
      'mediacentre-container',
      'agenda-container',
      'useful-links-container',
      'briefme-container',
      'qwant-container',
      'universalis-container',
      'generation-hdf-container',
      'cantine-container',
      'edumalin-container',
      'rss-container',
      'screen-time-container',
      'stop-3018-container',
      'allo-region-container',
    ]);
  });

  it('makes Communities span both columns on desktop and the others one', () => {
    render(<Root />);

    const spanOf = (testId: string) =>
      screen.getByTestId(testId).parentElement?.dataset.span;
    expect(spanOf('communities-container')).toBe('2');
    expect(spanOf('agenda-container')).toBe('1');
    expect(spanOf('mediacentre-container')).toBe('1');
  });

  it('hides a widget the user turned off', () => {
    mocks.useWidgetPreferences.mockReturnValue(
      preferences({ isVisible: (name: string) => name !== 'agenda-widget' }),
    );

    render(<Root />);

    expect(screen.queryByTestId('agenda-container')).not.toBeInTheDocument();
    expect(screen.getByTestId('universalis-container')).toBeInTheDocument();
  });

  it('keeps a locked widget displayed even if its preference is off', () => {
    mocks.useWidgetPreferences.mockReturnValue(
      preferences({
        isVisible: () => false,
        isLocked: (name: string) => name === 'agenda-widget',
      }),
    );

    render(<Root />);

    expect(screen.getByTestId('agenda-container')).toBeInTheDocument();
    expect(
      screen.queryByTestId('universalis-container'),
    ).not.toBeInTheDocument();
  });

  it('hides a widget that is not deployed for the user', () => {
    mocks.useWidgetPreferences.mockReturnValue(
      preferences({ widgets: [{ name: 'communities-widget' }] }),
    );

    render(<Root />);

    expect(screen.queryByTestId('agenda-container')).not.toBeInTheDocument();
    expect(screen.getByTestId('communities-container')).toBeInTheDocument();
  });

  it('hides a pinned widget without the right of its application', () => {
    mocks.useWidgetPreferences.mockReturnValue(
      preferences({
        workflows: [],
        isLocked: (name: string) => name === 'communities-widget',
      }),
    );

    render(<Root />);

    expect(
      screen.queryByTestId('communities-container'),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId('agenda-container')).toBeInTheDocument();
  });
});
