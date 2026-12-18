import { renderHook } from '@testing-library/react';
import { useHomepageWidgets } from './useHomepageWidgets';

const mocks = vi.hoisted(() => ({
  useWidgetPreferences: vi.fn(),
  useWidgetsOrder: vi.fn(),
}));

vi.mock('./useWidgetsOrder', () => ({
  useWidgetsOrder: mocks.useWidgetsOrder,
}));

vi.mock('./useWidgetPreferences', () => ({
  useWidgetPreferences: mocks.useWidgetPreferences,
}));

vi.mock('@edifice.io/react/homepage', () => {
  const stub = () => null;
  return {
    AgendaContainer: stub,
    AlloRegionContainer: stub,
    AvantagesContainer: stub,
    BriefMeContainer: stub,
    CantineContainer: stub,
    CommunitiesContainer: stub,
    EdumalinContainer: stub,
    ScreenTimeContainer: stub,
    Stop3018Container: stub,
    GenerationHdfContainer: stub,
    QwantContainer: stub,
    RssContainer: stub,
    UniversalisContainer: stub,
    MediacentreContainer: stub,
    CarnetDeBordContainer: stub,
    UsefulLinksContainer: stub,
  };
});

const setPreferences = ({
  deployed,
  visible = (_name, defaultVisible) => defaultVisible,
  locked = () => false,
  profiles = ['Teacher'],
  // Right of the application behind `communities-widget`
  workflows = ['community.access'],
}: {
  deployed: string[];
  visible?: (name: string, defaultVisible: boolean) => boolean;
  locked?: (name: string) => boolean;
  profiles?: string[];
  workflows?: string[];
}) =>
  mocks.useWidgetPreferences.mockReturnValue({
    widgets: deployed.map((name) => ({ name })),
    profiles,
    workflows,
    isVisible: visible,
    isLocked: locked,
  });

const setOrder = (
  entries: (string | { name: string; defaultVisibleFor?: string[] })[],
  isLoading = false,
) =>
  mocks.useWidgetsOrder.mockReturnValue({
    order: entries.map((entry) =>
      typeof entry === 'string' ? { name: entry } : entry,
    ),
    isLoading,
  });

const names = (list: { name: string }[]) => list.map((w) => w.name);

describe('useHomepageWidgets', () => {
  beforeEach(() => {
    setOrder([
      'communities-widget',
      'agenda-widget',
      'universalis-widget',
      'cantine-widget',
    ]);
  });

  it('lists the deployed catalog widgets in the configured order', () => {
    // Deliberately given in another order than the configured one
    setPreferences({
      deployed: [
        'cantine-widget',
        'universalis-widget',
        'agenda-widget',
        'communities-widget',
      ],
    });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(names(result.current.available)).toEqual([
      'communities-widget',
      'agenda-widget',
      'universalis-widget',
      'cantine-widget',
    ]);
  });

  it('follows the order given by the project', () => {
    setOrder(['cantine-widget', 'agenda-widget']);
    setPreferences({ deployed: ['agenda-widget', 'cantine-widget'] });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(names(result.current.available)).toEqual([
      'cantine-widget',
      'agenda-widget',
    ]);
  });

  it('hides deployed widgets absent from the order', () => {
    setOrder(['agenda-widget']);
    setPreferences({ deployed: ['agenda-widget', 'cantine-widget'] });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(names(result.current.available)).toEqual(['agenda-widget']);
    expect(names(result.current.displayed)).toEqual(['agenda-widget']);
  });

  describe('with an order of its own (CRNA homepage)', () => {
    const crnaOrder = [
      { name: 'avantages-widget' },
      { name: 'cantine-widget' },
    ];

    it('reads the order with that one as fallback', () => {
      setPreferences({ deployed: ['avantages-widget'] });

      renderHook(() => useHomepageWidgets({ fallbackOrder: crnaOrder }));

      expect(mocks.useWidgetsOrder).toHaveBeenCalledWith({
        fallback: crnaOrder,
      });
    });

    it('keeps the display rules: deployed, hidden, locked', () => {
      setOrder([
        'agenda-widget',
        'cantine-widget',
        'rss-widget',
        'universalis-widget',
      ]);
      setPreferences({
        deployed: ['agenda-widget', 'cantine-widget', 'rss-widget'],
        visible: (name) => name !== 'cantine-widget' && name !== 'rss-widget',
        locked: (name) => name === 'rss-widget',
      });

      const { result } = renderHook(() =>
        useHomepageWidgets({ fallbackOrder: crnaOrder }),
      );

      expect(names(result.current.displayed)).toEqual([
        'agenda-widget',
        'rss-widget',
      ]);
    });

    it('resolves the "Mes avantages" widget', () => {
      setOrder(['avantages-widget']);
      setPreferences({ deployed: ['avantages-widget'] });

      const { result } = renderHook(() =>
        useHomepageWidgets({ fallbackOrder: crnaOrder }),
      );

      expect(names(result.current.displayed)).toEqual(['avantages-widget']);
    });
  });

  it('lists nothing while the order is loading', () => {
    setOrder(['agenda-widget'], true);
    setPreferences({ deployed: ['agenda-widget'] });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(result.current.isLoading).toBe(true);
    expect(result.current.available).toEqual([]);
  });

  it('ignores deployed widgets the new homepage does not handle', () => {
    setOrder(['agenda-widget', 'mood', 'notes']);
    setPreferences({ deployed: ['agenda-widget', 'mood', 'notes'] });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(names(result.current.available)).toEqual(['agenda-widget']);
  });

  it('lists nothing when no handled widget is deployed', () => {
    setPreferences({ deployed: [] });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(result.current.available).toEqual([]);
    expect(result.current.displayed).toEqual([]);
  });

  it('displays widgets only when deployed and not hidden', () => {
    setPreferences({
      deployed: ['agenda-widget', 'universalis-widget'],
      visible: (name) => name !== 'agenda-widget',
    });

    const { result } = renderHook(() => useHomepageWidgets());

    const displayed = names(result.current.displayed);
    expect(displayed).toContain('universalis-widget');
    expect(displayed).not.toContain('agenda-widget');
    expect(displayed).not.toContain('communities-widget');
  });

  it('keeps a locked widget displayed whatever its preference', () => {
    setPreferences({
      deployed: ['agenda-widget'],
      visible: () => false,
      locked: (name) => name === 'agenda-widget',
    });

    const { result } = renderHook(() => useHomepageWidgets());

    expect(names(result.current.displayed)).toContain('agenda-widget');
  });

  it.each(['Student', 'Relative', 'Teacher', 'Personnel', 'Guest'])(
    'lists and displays the 3018 widget for a %s it is deployed for',
    (profile) => {
      setOrder(['stop-3018-widget']);
      setPreferences({ deployed: ['stop-3018-widget'], profiles: [profile] });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.available)).toEqual(['stop-3018-widget']);
      expect(names(result.current.displayed)).toEqual(['stop-3018-widget']);
    },
  );

  describe('application right', () => {
    beforeEach(() => setOrder(['communities-widget', 'agenda-widget']));

    it('neither lists nor displays a widget without the right of its application', () => {
      setPreferences({
        deployed: ['communities-widget', 'agenda-widget'],
        workflows: [],
      });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.available)).toEqual(['agenda-widget']);
      expect(names(result.current.displayed)).toEqual(['agenda-widget']);
    });

    it('leaves it out even when an admin pinned it', () => {
      setPreferences({
        deployed: ['communities-widget', 'agenda-widget'],
        workflows: [],
        locked: (name) => name === 'communities-widget',
      });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.available)).toEqual(['agenda-widget']);
      expect(names(result.current.displayed)).toEqual(['agenda-widget']);
    });

    it.each(['community.access', 'community.create'])(
      'lists and displays it with the %s right',
      (workflow) => {
        setPreferences({
          deployed: ['communities-widget'],
          workflows: [workflow],
        });

        const { result } = renderHook(() => useHomepageWidgets());

        expect(names(result.current.available)).toEqual(['communities-widget']);
        expect(names(result.current.displayed)).toEqual(['communities-widget']);
      },
    );

    it('keeps it displayed when pinned and the right is granted', () => {
      setPreferences({
        deployed: ['communities-widget'],
        visible: () => false,
        locked: (name) => name === 'communities-widget',
      });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.available)).toEqual(['communities-widget']);
      expect(names(result.current.displayed)).toEqual(['communities-widget']);
    });

    it('does not require any right for a widget without application', () => {
      setPreferences({ deployed: ['agenda-widget'], workflows: [] });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.displayed)).toEqual(['agenda-widget']);
    });

    describe('Allô Région', () => {
      beforeEach(() => setOrder(['allo-region-widget']));

      const available = (deployed: string[], workflows: string[]) => {
        setPreferences({ deployed, workflows });
        const { result } = renderHook(() => useHomepageWidgets());
        return names(result.current.available);
      };

      it('is listed with the widget and the application rights', () => {
        expect(
          available(['allo-region-widget'], ['alloregion.access']),
        ).toEqual(['allo-region-widget']);
      });

      it('is left out with the widget right alone', () => {
        expect(available(['allo-region-widget'], [])).toEqual([]);
      });

      it('is left out with the application right alone', () => {
        expect(available([], ['alloregion.access'])).toEqual([]);
      });
    });
  });

  describe('default visibility by profile', () => {
    const communities = {
      name: 'communities-widget',
      defaultVisibleFor: ['Teacher', 'Student'],
    };

    beforeEach(() => setOrder([communities, 'agenda-widget']));

    it.each(['Teacher', 'Student'])(
      'displays it by default for a %s',
      (profile) => {
        setPreferences({
          deployed: ['communities-widget', 'agenda-widget'],
          profiles: [profile],
        });

        const { result } = renderHook(() => useHomepageWidgets());

        expect(names(result.current.displayed)).toEqual([
          'communities-widget',
          'agenda-widget',
        ]);
      },
    );

    it.each(['Relative', 'Personnel', 'Guest'])(
      'hides it by default for a %s, but still lists it in the panel',
      (profile) => {
        setPreferences({
          deployed: ['communities-widget', 'agenda-widget'],
          profiles: [profile],
        });

        const { result } = renderHook(() => useHomepageWidgets());

        expect(names(result.current.available)).toEqual([
          'communities-widget',
          'agenda-widget',
        ]);
        expect(names(result.current.displayed)).toEqual(['agenda-widget']);
      },
    );

    it('keeps the choice of the user over the default', () => {
      setPreferences({
        deployed: ['communities-widget', 'agenda-widget'],
        profiles: ['Relative'],
        visible: (name) => name === 'communities-widget',
      });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.displayed)).toEqual(['communities-widget']);
    });

    it('always displays it to a profile hidden by default when it is locked', () => {
      setPreferences({
        deployed: ['communities-widget'],
        profiles: ['Guest'],
        locked: (name) => name === 'communities-widget',
      });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(names(result.current.displayed)).toEqual(['communities-widget']);
    });

    it('hides it for a user without profile', () => {
      setPreferences({ deployed: ['communities-widget'], profiles: [] });

      const { result } = renderHook(() => useHomepageWidgets());

      expect(result.current.displayed).toEqual([]);
    });
  });
});
