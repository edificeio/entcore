import { useInView } from 'react-intersection-observer';

/** Distance to the screen from which an element counts as near it. */
const MARGIN = '200px';

/**
 * Tell when an element first gets near the screen, to load its data only then.
 * The document is the root: with the default one, the margin is ignored in an
 * iframe, which is how the admin console embeds this app.
 */
export const useNearScreen = () => {
  const { ref, inView } = useInView({
    root: document as unknown as Element,
    rootMargin: MARGIN,
    triggerOnce: true,
  });
  return { ref, isNearScreen: inView };
};
