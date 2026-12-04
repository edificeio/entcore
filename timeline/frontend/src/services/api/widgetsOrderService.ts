import { odeServices } from '@edifice.io/client';

export interface WidgetOrderEntry {
  /** Name of the widget in the platform catalog (`user.widgets`). */
  name: string;
  /** Whether the widget spans every column of the homepage grid. */
  fullWidth?: boolean;
  /**
   * Profiles (`Teacher`, `Student`, `Relative`, `Personnel`, `Guest`) for which
   * the widget is displayed until the user chooses otherwise. Absent: it is
   * displayed by default for everyone.
   */
  defaultVisibleFor?: string[];
}

/**
 * Order of the homepage widgets, deployed with the platform assets
 * (`assets/widgets/widgets-order.json`) until a backend API exists.
 *
 * The file maps a hostname to the order of that project, `default` being used
 * for the hostnames it does not list:
 * `{ "default": [...], "ent.example.fr": [...] }`.
 * The former format, a bare array, is still read as the `default` one.
 */
export const WIDGETS_ORDER_URL = '/assets/widgets/widgets-order.json';

/** Key of the order used for the hostnames the file does not list. */
export const DEFAULT_ORDER_KEY = 'default';

const isEntry = (value: unknown): value is WidgetOrderEntry => {
  if (typeof value !== 'object' || value === null) return false;
  const { name, defaultVisibleFor } = value as WidgetOrderEntry;
  return (
    typeof name === 'string' &&
    (defaultVisibleFor === undefined ||
      (Array.isArray(defaultVisibleFor) &&
        defaultVisibleFor.every((profile) => typeof profile === 'string')))
  );
};

const isOrder = (value: unknown): value is WidgetOrderEntry[] =>
  Array.isArray(value) && value.every(isEntry);

const hasOwn = (object: object, key: string) =>
  Object.prototype.hasOwnProperty.call(object, key);

/**
 * Picks the order of a hostname in the content of the deployed file: its own
 * one, else the `default` one. An invalid order is skipped as a whole, so one
 * broken project does not affect the others. `null` when nothing is usable.
 */
export const pickOrder = (
  content: unknown,
  hostname: string,
): WidgetOrderEntry[] | null => {
  if (isOrder(content)) return content;
  if (typeof content !== 'object' || content === null) return null;
  for (const key of [hostname, DEFAULT_ORDER_KEY]) {
    if (!hasOwn(content, key)) continue;
    const order = (content as Record<string, unknown>)[key];
    if (isOrder(order)) return order;
  }
  return null;
};

export const widgetsOrderService = {
  /**
   * Resolves `null` when the project provides no (valid) order, so that the
   * caller can fall back to its default one.
   */
  getOrder: async (
    hostname: string = window.location.hostname,
  ): Promise<WidgetOrderEntry[] | null> => {
    try {
      const content: unknown = await odeServices.http().get(WIDGETS_ORDER_URL);
      if (odeServices.http().isResponseError()) return null;
      return pickOrder(content, hostname);
    } catch {
      return null;
    }
  },
};
