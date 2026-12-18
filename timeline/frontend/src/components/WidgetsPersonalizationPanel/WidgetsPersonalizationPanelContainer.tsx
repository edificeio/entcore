import { WidgetsPersonalizationPanel } from '@edifice.io/react/homepage';
import { useI18n } from '~/hooks/useI18n';
import { useHomepageWidgets } from '~/hooks/useHomepageWidgets';
import { useWidgetPreferences } from '~/hooks/useWidgetPreferences';
import { WidgetOrderEntry } from '~/services';
import { getWidgetIcon } from './widgetIcons';

export interface WidgetsPersonalizationPanelContainerProps {
  onClose: () => void;
  /**
   * Order of a page with widgets of its own (the CRNA homepage), the same one
   * as the page, so that the panel lists the widgets it displays.
   */
  fallbackOrder?: WidgetOrderEntry[];
}

/**
 * `IWidgetModel.i18n` is a resource path (e.g.
 * "/assets/widgets/school-widget/i18n"), not a translation key — it was
 * never used to resolve a label, even in the legacy AngularJS portal.
 * That older widget picker (the direct predecessor of this panel, in
 * `timeline/src/main/resources/public/template/settings.html`) keyed off
 * `widget.name` instead, under `timeline.settings.<name>` — the same
 * `timeline` i18n namespace already loaded here. Reuse that convention, with
 * a readable name-derived fallback for anything not covered by it.
 */
function fallbackLabel(name: string): string {
  const words = name.replace(/-widget$/, '').split(/[-_]/);
  return words
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(' ');
}

function widgetLabel(
  widget: { name: string },
  t: (key: string, options?: Record<string, unknown>) => string,
): string {
  // `timeline.widgets.<name>` holds the labels written for this panel; the
  // legacy `timeline.settings.<name>` ones are only a fallback, as they are
  // shared with the old homepage and cannot be changed for the new one alone.
  return t(`timeline.widgets.${widget.name}`, {
    defaultValue: t(`timeline.settings.${widget.name}`, {
      defaultValue: fallbackLabel(widget.name),
    }),
  });
}

export function WidgetsPersonalizationPanelContainer({
  onClose,
  fallbackOrder,
}: WidgetsPersonalizationPanelContainerProps) {
  const { t } = useI18n();
  const { isLoading, isVisible, isLocked, toggleWidget } =
    useWidgetPreferences();
  const { available, isLoading: isOrderLoading } = useHomepageWidgets({
    fallbackOrder,
  });

  const items = available.map((widget) => ({
    id: widget.name,
    label: widgetLabel({ name: widget.name }, t),
    icon: getWidgetIcon(widget.name),
    checked: isVisible(widget.name, widget.defaultVisible),
    locked: isLocked(widget.name),
  }));

  const handleToggle = (name: string) =>
    toggleWidget(
      name,
      available.find((widget) => widget.name === name)?.defaultVisible,
    );

  return (
    <WidgetsPersonalizationPanel
      items={items}
      isLoading={isLoading || isOrderLoading}
      onToggle={handleToggle}
      onClose={onClose}
    />
  );
}

WidgetsPersonalizationPanelContainer.displayName =
  'WidgetsPersonalizationPanelContainer';
