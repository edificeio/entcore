import { useEffect } from 'react';
import fallbackFaviconUrl from '~/assets/favicon.svg';

/**
 * Sets the page favicon from the platform theme
 * (`/assets/themes/${childTheme}/img/illustrations/favicon.ico`), like the
 * other fronts do. When the theme has no favicon (or none is known), falls
 * back on the Edifice favicon bundled with the app.
 */
export const useWayfFavicon = (childTheme?: string) => {
  useEffect(() => {
    const link = document.getElementById('favicon') as HTMLLinkElement | null;
    if (!link) return;

    if (!childTheme) {
      link.href = fallbackFaviconUrl;
      return;
    }

    const themeFaviconUrl = `/assets/themes/${childTheme}/img/illustrations/favicon.ico`;
    let cancelled = false;
    const probe = new Image();
    probe.onload = () => {
      if (!cancelled) link.href = themeFaviconUrl;
    };
    probe.onerror = () => {
      if (!cancelled) link.href = fallbackFaviconUrl;
    };
    probe.src = themeFaviconUrl;

    return () => {
      cancelled = true;
    };
  }, [childTheme]);
};
