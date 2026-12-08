import { configure } from '@testing-library/react';
import {
  resetIntersectionMocking,
  setupIntersectionMocking,
} from 'react-intersection-observer/test-utils';

// The first render of a test file waits for EdificeClientProvider to initialise
// and for cold module transforms: the 1s default made findBy* queries flaky,
// and 3s was nearly used up locally. Keep it below the Vitest testTimeout.
configure({ asyncUtilTimeout: 5000 });

/**
 * jsdom has no IntersectionObserver: mock it so tests can drive useInView.
 * The library builds its mock from an arrow function, which `new` rejects
 * since Vitest 4: wrap it in a regular function so it stays constructible.
 */
const constructibleFn = ((impl: (...args: unknown[]) => unknown) =>
  vi.fn(function (...args: unknown[]) {
    return impl(...args);
  })) as unknown as Parameters<typeof setupIntersectionMocking>[0];

beforeEach(() => setupIntersectionMocking(constructibleFn));
afterEach(() => resetIntersectionMocking());
