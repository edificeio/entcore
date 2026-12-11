import { Component, type ErrorInfo, type ReactNode } from 'react';

interface Props {
  /** Shown instead of the children once they failed. */
  fallback: ReactNode;
  /** Changing it (another copy) gives the children another chance. */
  resetKey: unknown;
  children: ReactNode;
}

interface State {
  failed: boolean;
}

/**
 * Keeps a failure of the editor (chunk not loaded after a redeployment, node
 * view throwing on unexpected data) inside the copy, instead of replacing the
 * whole case page by the route error page.
 */
export class RichContentErrorBoundary extends Component<Props, State> {
  state: State = { failed: false };

  static getDerivedStateFromError(): State {
    return { failed: true };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('[RichContent] the copy could not be rendered', error, info);
  }

  componentDidUpdate(previous: Props) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) {
      this.setState({ failed: false });
    }
  }

  render() {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}
