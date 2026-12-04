import { useEffect, useLayoutEffect, useRef, type RefObject } from 'react';
import { useBlocker } from 'react-router-dom';

/**
 * Asks for a confirmation before leaving the page while `when` holds:
 * - navigations inside the app are blocked, the returned blocker drives the
 *   confirmation dialog (`proceed` to leave, `reset` to stay);
 * - leaving the app (reload, closed tab, console links) only allows the
 *   browser's own confirmation.
 *
 * @param bypassRef - Read synchronously at navigation time: once true, every
 * navigation goes through, e.g. the one that follows a successful save, before
 * `when` gets re-rendered as false.
 */
export function useLeaveGuard(when: boolean, bypassRef: RefObject<boolean>) {
  // useBlocker only picks up a new condition in a passive effect, after a
  // <Navigate> rendered meanwhile has already navigated: the live condition
  // goes through a ref, updated by a layout effect, which runs before any
  // passive effect
  const whenRef = useRef(false);
  useLayoutEffect(() => {
    whenRef.current = when;
  }, [when]);

  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      whenRef.current &&
      !bypassRef.current &&
      currentLocation.pathname !== nextLocation.pathname,
  );

  useEffect(() => {
    if (!when) return;
    const warn = (event: BeforeUnloadEvent) => {
      if (bypassRef.current) return;
      event.preventDefault();
      // Still required by some browsers to show the confirmation
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [when, bypassRef]);

  return blocker;
}
