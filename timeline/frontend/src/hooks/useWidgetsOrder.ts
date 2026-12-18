import { useQuery } from '@tanstack/react-query';
import widgetsDefaultOrder from '~/config/widgets.json';
import { WidgetOrderEntry, widgetsOrderService } from '~/services';

export const WIDGETS_ORDER_QUERY_KEY = ['widgets', 'order'];

/**
 * Display order of the homepage widgets: the one of the current hostname in
 * `assets/widgets/widgets-order.json` (else its `default` one), or the
 * embedded default (`config/widgets.json`) when the file provides none.
 * A page with an order of its own (the CRNA homepage) gives it as `fallback`:
 * only the order of its hostname is then read in the file, else `fallback`
 * (neither the `default` key of the file nor the embedded default).
 */
export function useWidgetsOrder({
  fallback,
}: { fallback?: WidgetOrderEntry[] } = {}): {
  order: WidgetOrderEntry[];
  isLoading: boolean;
} {
  const hostOnly = fallback !== undefined;
  const { data, isLoading } = useQuery({
    // Both readings of the file are cached apart
    queryKey: hostOnly
      ? [...WIDGETS_ORDER_QUERY_KEY, 'host-only']
      : WIDGETS_ORDER_QUERY_KEY,
    queryFn: () => widgetsOrderService.getOrder(undefined, { hostOnly }),
    // Static file, only changed by a deployment
    staleTime: Infinity,
  });

  return {
    order: data ?? fallback ?? (widgetsDefaultOrder as WidgetOrderEntry[]),
    isLoading,
  };
}
