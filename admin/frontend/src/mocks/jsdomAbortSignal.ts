/**
 * Vitest 2 (catalog:react-fronts) replaces the global AbortSignal with jsdom's,
 * but keeps Node's Request, which rejects a jsdom signal. React Router's data
 * router builds a Request with such a signal on every navigation, so any test
 * that navigates fails with "Expected signal to be an instance of AbortSignal".
 *
 * The Request below is built without the signal, then exposes the jsdom one:
 * the router still sees navigations being aborted.
 * Remove once the React frontends move to a Vitest that handles it (ENABLING-1407).
 */
const NodeRequest = globalThis.Request;

class JsdomSignalRequest extends NodeRequest {
  constructor(input: RequestInfo | URL, init?: RequestInit) {
    const { signal, ...rest } = init ?? {};
    super(input, rest);
    if (signal) {
      Object.defineProperty(this, 'signal', { value: signal });
    }
  }
}

globalThis.Request = JsdomSignalRequest;
