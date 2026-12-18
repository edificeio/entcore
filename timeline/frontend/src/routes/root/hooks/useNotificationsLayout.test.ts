import { act, renderHook } from '@testing-library/react';
import { useEffect } from 'react';
import { useNotificationsLayout } from './useNotificationsLayout';

const STORAGE_KEY = 'timeline:notificationsOpen';

const mocks = vi.hoisted(() => ({
  useUser: vi.fn(),
  useBreakpoint: vi.fn(),
  updateOverlayOpen: vi.fn(),
}));

vi.mock('@edifice.io/react', () => ({
  useBreakpoint: mocks.useBreakpoint,
  useOverlay: () => ({ updateOverlayOpen: mocks.updateOverlayOpen }),
  useUser: mocks.useUser,
}));

const asUser = (userId?: string) =>
  mocks.useUser.mockReturnValue({ user: userId ? { userId } : undefined });

const onDesktop = () =>
  mocks.useBreakpoint.mockReturnValue({ sm: true, md: true });
const onMobile = () =>
  mocks.useBreakpoint.mockReturnValue({ sm: true, md: false });

const renderLayout = () =>
  renderHook(() => useNotificationsLayout({ isWidgetsPanelOpen: false }));

const stored = () => JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null');

describe('useNotificationsLayout', () => {
  beforeEach(() => {
    localStorage.clear();
    onDesktop();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    mocks.updateOverlayOpen.mockClear();
  });

  describe('without a stored choice', () => {
    it('opens the panel by default on desktop, without recording a choice', () => {
      asUser('user-1');
      const { result } = renderLayout();

      expect(result.current.isSidebarOpen).toBe(true);
      expect(localStorage.getItem(STORAGE_KEY)).toBeNull();
    });

    it('keeps the panel closed by default on mobile', () => {
      onMobile();
      asUser('user-1');
      renderLayout();

      expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(false);
      expect(localStorage.getItem(STORAGE_KEY)).toBeNull();
    });

    it('ignores the legacy shared boolean format', () => {
      localStorage.setItem(STORAGE_KEY, 'false');
      asUser('user-1');
      const { result } = renderLayout();

      expect(result.current.isSidebarOpen).toBe(true);
    });

    it('recovers from an invalid stored value', () => {
      localStorage.setItem(STORAGE_KEY, '{');
      asUser('user-1');
      const { result } = renderLayout();

      expect(result.current.isSidebarOpen).toBe(true);

      act(() => result.current.closeNotifications());

      expect(stored()).toEqual({ 'user-1': false });
    });
  });

  describe("user's choice", () => {
    it('records closing the panel, which then overrides the desktop default', () => {
      asUser('user-1');
      const { result, unmount } = renderLayout();

      act(() => result.current.closeNotifications());

      expect(result.current.isSidebarOpen).toBe(false);
      expect(stored()).toEqual({ 'user-1': false });

      unmount();
      const { result: next } = renderLayout();
      expect(next.current.isSidebarOpen).toBe(false);
    });

    it('records opening the panel, which then overrides the mobile default', () => {
      onMobile();
      asUser('user-1');
      const { result } = renderLayout();

      act(() => result.current.toggleNotifications());

      expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(true);
      expect(stored()).toEqual({ 'user-1': true });
    });

    it("does not override another user's choice", () => {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ 'user-1': false }));
      asUser('user-2');
      const { result } = renderLayout();
      expect(result.current.isSidebarOpen).toBe(true);

      act(() => result.current.toggleNotifications());

      expect(result.current.isSidebarOpen).toBe(false);
      expect(stored()).toEqual({ 'user-1': false, 'user-2': false });
    });

    it("restores the user's choice once the session is loaded", () => {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ 'user-1': false }));
      asUser(undefined);
      const { result, rerender } = renderLayout();
      expect(result.current.isSidebarOpen).toBe(true);

      asUser('user-1');
      rerender();

      expect(result.current.isSidebarOpen).toBe(false);
      expect(stored()).toEqual({ 'user-1': false });
    });

    it('never shows the sidebar once the user who closed it is known', () => {
      // Session and init can arrive on the same render: the sidebar must not
      // be committed open from the default used while loading.
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ 'user-1': false }));
      asUser(undefined);
      const committedOnceKnown: boolean[] = [];
      const { rerender } = renderHook(() => {
        const layout = useNotificationsLayout({ isWidgetsPanelOpen: false });
        const isUserKnown = !!mocks.useUser().user;
        useEffect(() => {
          if (isUserKnown) committedOnceKnown.push(layout.isSidebarOpen);
        });
        return layout;
      });

      asUser('user-1');
      rerender();

      expect(committedOnceKnown).toEqual([false]);
    });
  });

  describe('hideNotifications (mobile layout constraint)', () => {
    it('hides the panel without recording a choice', () => {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ 'user-1': true }));
      onMobile();
      asUser('user-1');
      const { result } = renderLayout();
      expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(true);

      act(() => result.current.hideNotifications());

      expect(mocks.updateOverlayOpen).toHaveBeenLastCalledWith(false);
      expect(stored()).toEqual({ 'user-1': true });
    });

    it('keeps the desktop default when the window is widened afterwards', () => {
      onMobile();
      asUser('user-1');
      const { result, rerender } = renderLayout();

      act(() => result.current.hideNotifications());
      onDesktop();
      rerender();

      expect(result.current.isSidebarOpen).toBe(true);
      expect(localStorage.getItem(STORAGE_KEY)).toBeNull();
    });
  });

  it('does not write anything while the user is unknown', () => {
    asUser(undefined);
    const { result } = renderLayout();

    act(() => result.current.toggleNotifications());

    expect(result.current.isSidebarOpen).toBe(false);
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull();
  });

  it('still toggles the panel when the storage is unavailable', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('QuotaExceededError');
    });
    asUser('user-1');
    const { result } = renderLayout();

    act(() => result.current.toggleNotifications());

    expect(result.current.isSidebarOpen).toBe(false);
  });
});
