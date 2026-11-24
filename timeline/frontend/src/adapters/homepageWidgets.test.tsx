import { resolveHomepageWidgets } from './homepageWidgets';

vi.mock('@edifice.io/react/homepage', () => {
  const stub = () => null;
  return {
    AgendaContainer: stub,
    AlloRegionContainer: stub,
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

vi.mock('~/demo/widgets', () => {
  const stub = () => null;
  return {
    AgendaDemo: stub,
    AlloRegionDemo: stub,
    AvantagesDemo: stub,
    BriefMeDemo: stub,
    CantineDemo: stub,
    CarnetDeBordDemo: stub,
    CommunitiesDemo: stub,
    EdumalinDemo: stub,
    GenerationHdfDemo: stub,
    MediacentreDemo: stub,
    QwantDemo: stub,
    RssDemo: stub,
    ScreenTimeDemo: stub,
    Stop3018Demo: stub,
    TimetableDemo: stub,
    UniversalisDemo: stub,
    UsefulLinksDemo: stub,
  };
});

const names = (order: { name: string; fullWidth?: boolean }[]) =>
  resolveHomepageWidgets(order).map((widget) => widget.name);

describe('resolveHomepageWidgets', () => {
  it('keeps the order given and the full width flag', () => {
    const widgets = resolveHomepageWidgets([
      { name: 'agenda-widget' },
      { name: 'communities-widget', fullWidth: true },
    ]);

    expect(widgets.map((widget) => widget.name)).toEqual([
      'agenda-widget',
      'communities-widget',
    ]);
    expect(widgets.map((widget) => widget.fullWidth)).toEqual([false, true]);
  });

  it('ignores the widgets the homepage does not handle', () => {
    expect(names([{ name: 'agenda-widget' }, { name: 'mood' }])).toEqual([
      'agenda-widget',
    ]);
  });

  it('keeps only the first entry of a repeated widget', () => {
    const widgets = resolveHomepageWidgets([
      { name: 'agenda-widget' },
      { name: 'rss-widget' },
      { name: 'agenda-widget', fullWidth: true },
    ]);

    expect(widgets.map((widget) => widget.name)).toEqual([
      'agenda-widget',
      'rss-widget',
    ]);
    expect(widgets[0].fullWidth).toBe(false);
  });

  it.each(['constructor', '__proto__', 'toString', 'hasOwnProperty'])(
    'does not resolve the inherited object key "%s" to a component',
    (name) => {
      expect(names([{ name }, { name: 'agenda-widget' }])).toEqual([
        'agenda-widget',
      ]);
    },
  );

  it('keeps the profiles a widget is displayed for by default', () => {
    const [communities, agenda] = resolveHomepageWidgets([
      { name: 'communities-widget', defaultVisibleFor: ['Teacher'] },
      { name: 'agenda-widget' },
    ]);

    expect(communities.defaultVisibleFor).toEqual(['Teacher']);
    expect(agenda.defaultVisibleFor).toBeUndefined();
  });

  it('gives the application rights a widget depends on', () => {
    const [communities, agenda] = resolveHomepageWidgets([
      { name: 'communities-widget' },
      { name: 'agenda-widget' },
    ]);

    expect(communities.requiredWorkflows).toEqual([
      'community.access',
      'community.create',
    ]);
    expect(agenda.requiredWorkflows).toBeUndefined();
  });
});
