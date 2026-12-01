import {
  type ReactNode,
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from 'react';
import './ScrollArea.css';

interface ScrollAreaProps {
  children: ReactNode;
  /**
   * When this value changes, the scroll goes back to the top. The previous
   * scroll position is kept in the `--wayf-scroll-offset` CSS variable so the
   * content going away can stay where it visually was.
   */
  resetKey?: unknown;
}

// Tolerance (px) absorbing sub-pixel rounding of scroll metrics.
const EDGE_TOLERANCE = 1;

// CSS variable holding the scroll position before the last reset.
const SCROLL_OFFSET_VAR = '--wayf-scroll-offset';

/**
 * Vertical scroll container that overlays a shadow on the top/bottom edge
 * while content remains hidden in that direction, so a clipped item is
 * noticeable even when the scrollbar is hidden (overlay scrollbars).
 */
export const ScrollArea = ({ children, resetKey }: ScrollAreaProps) => {
  const viewportRef = useRef<HTMLDivElement>(null);
  // Last scroll position seen by a scroll event: the browser may already have
  // clamped `scrollTop` when new, shorter content is rendered.
  const lastScrollTopRef = useRef(0);
  const previousResetKeyRef = useRef(resetKey);
  const [hasMoreAbove, setHasMoreAbove] = useState(false);
  const [hasMoreBelow, setHasMoreBelow] = useState(false);

  const updateShadows = useCallback(() => {
    const viewport = viewportRef.current;
    if (!viewport) return;
    const { scrollTop, clientHeight, scrollHeight } = viewport;
    setHasMoreAbove(scrollTop > EDGE_TOLERANCE);
    setHasMoreBelow(scrollTop + clientHeight < scrollHeight - EDGE_TOLERANCE);
  }, []);

  const handleScroll = useCallback(() => {
    const viewport = viewportRef.current;
    if (viewport) lastScrollTopRef.current = viewport.scrollTop;
    updateShadows();
  }, [updateShadows]);

  useLayoutEffect(() => {
    if (previousResetKeyRef.current === resetKey) return;
    previousResetKeyRef.current = resetKey;
    const viewport = viewportRef.current;
    if (!viewport) return;
    viewport.style.setProperty(
      SCROLL_OFFSET_VAR,
      `${lastScrollTopRef.current}px`,
    );
    viewport.scrollTop = 0;
    lastScrollTopRef.current = 0;
    updateShadows();
  }, [resetKey, updateShadows]);

  useEffect(() => {
    const viewport = viewportRef.current;
    if (!viewport) return;
    updateShadows();
    const observers: Array<{ disconnect: () => void }> = [];
    if (typeof ResizeObserver !== 'undefined') {
      // Recompute when the viewport (window resize) or its content changes size.
      const resizeObserver = new ResizeObserver(updateShadows);
      resizeObserver.observe(viewport);
      Array.from(viewport.children).forEach((child) =>
        resizeObserver.observe(child),
      );
      observers.push(resizeObserver);
    }
    if (typeof MutationObserver !== 'undefined') {
      // Removing an absolutely positioned element (e.g. a slide going away)
      // shrinks the scrollable height without resizing any observed box.
      const mutationObserver = new MutationObserver(updateShadows);
      mutationObserver.observe(viewport, { childList: true, subtree: true });
      observers.push(mutationObserver);
    }
    return () => observers.forEach((observer) => observer.disconnect());
  }, [updateShadows]);

  return (
    <div className="wayf-scroll-area">
      <div
        ref={viewportRef}
        className="wayf-scroll-area__viewport"
        onScroll={handleScroll}
      >
        {children}
      </div>
      <span
        aria-hidden="true"
        className="wayf-scroll-area__shadow wayf-scroll-area__shadow--top"
        data-visible={hasMoreAbove}
      />
      <span
        aria-hidden="true"
        className="wayf-scroll-area__shadow wayf-scroll-area__shadow--bottom"
        data-visible={hasMoreBelow}
      />
    </div>
  );
};
