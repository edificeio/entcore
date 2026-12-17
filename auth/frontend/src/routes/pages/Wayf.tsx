import EdificeDefaultBackground from '@edifice.io/bootstrap/dist/images/backgrounds/edifice2d.png';
import { IconExternalLink } from '@edifice.io/react/icons';
import { animated, useTransition } from '@react-spring/web';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import edificeLogoUrl from '~/assets/edifice-logo.svg';
import { BackButton } from '~/components/BackButton';
import { PartnerLogos } from '~/components/PartnerLogos';
import { ProviderList } from '~/components/ProviderList';
import { ScrollArea } from '~/components/ScrollArea';
import { WelcomeMessage } from '~/components/WelcomeMessage';
import { useMobileLinkRedirect } from '~/hooks/useMobileLinkRedirect';
import { useWayfConfig } from '~/hooks/useWayfConfig';
import { useWayfFavicon } from '~/hooks/useWayfFavicon';
import { useWelcomeMessage } from '~/hooks/useWelcomeMessage';
import type { WayfParentProvider, WayfProvider } from '~/models/wayf';
import './Wayf.css';

// Fallback help URL used when the current language has no `wayf.link.help.url`
// translation (e.g. unsupported browser language), to avoid a broken/404 link.
// Mirrors the French (default) help target.
const DEFAULT_HELP_URL =
  'https://help.edifice.io/hc/fr/articles/18163736376604-Connexion-%C3%A0-votre-ENT';

export const WayfPage = () => {
  const { t } = useTranslation('auth');
  const [childTheme, setChildTheme] = useState<string | undefined>();
  const [breadcrumb, setBreadcrumb] = useState<WayfParentProvider[]>([]);
  const dirRef = useRef<1 | -1>(1);

  const { providers, partners, edificeLogoClickable = true } = useWayfConfig();
  const welcomeState = useWelcomeMessage();

  useMobileLinkRedirect();
  useWayfFavicon(childTheme);

  useEffect(() => {
    let theme = '';
    try {
      const content = document.getElementById('saml-wayf')?.textContent ?? '{}';
      const data = JSON.parse(content);
      if (typeof data.childTheme === 'string') theme = data.childTheme;
    } catch {
      // Malformed JSON — keep theme empty and fall back below.
    }
    // In dev the backend isn't there, so the Mustache placeholder is left as-is.
    if (theme && !theme.includes('{{')) {
      setChildTheme(theme);
    } else if (import.meta.env.DEV) {
      setChildTheme('theme-open-ent');
    }
  }, []);

  const handleProviderClick = (provider: WayfProvider) => {
    if (provider.children) {
      dirRef.current = 1;
      setBreadcrumb((prev) => [...prev, provider]);
    } else {
      window.location.href = provider.acs;
    }
  };

  const handleBack = () => {
    dirRef.current = -1;
    setBreadcrumb((prev) => prev.slice(0, -1));
  };

  const currentParent = breadcrumb[breadcrumb.length - 1];
  // Intermediate levels (e.g. "École") usually have no icon of their own: the
  // children inherit the closest icon found going up the breadcrumb.
  const inheritedIconKey = [...breadcrumb].reverse().find((p) => p.icon)?.icon;
  const transitionItem = {
    depth: breadcrumb.length,
    providers: currentParent ? currentParent.children : providers,
    parentIconKey: inheritedIconKey,
  };

  const transitions = useTransition(transitionItem, {
    keys: (item) => item.depth,
    from: () => ({
      transform: `translateX(${dirRef.current * 100}%)`,
      opacity: 0,
    }),
    enter: { transform: 'translateX(0%)', opacity: 1 },
    leave: () => ({
      transform: `translateX(${dirRef.current * -100}%)`,
      opacity: 0,
    }),
    config: { tension: 280, friction: 28 },
  });

  // The theme background wins when it exists; edifice2d is the default for every WAYF.
  const backgroundStyle = {
    backgroundImage: childTheme
      ? `url(/assets/themes/${childTheme}/img/background-wayf.png), url(${EdificeDefaultBackground})`
      : `url(${EdificeDefaultBackground})`,
  };

  return (
    <div className="wayf-layout" style={backgroundStyle}>
      {/* Zone éditoriale — gauche */}
      <div className="wayf-editorial">
        <WelcomeMessage state={welcomeState} />
        <PartnerLogos partners={partners} childTheme={childTheme} />
      </div>

      {/* Zone de sélection — droite */}
      <div className="wayf-selection">
        {/* Logo projet */}
        <div className="wayf-selection__logo-bar">
          {childTheme && (
            <img
              className="wayf-logo"
              src={`/assets/themes/${childTheme}/img/logo-wayf.png`}
              alt="logo"
            />
          )}
        </div>

        {/* Espace authentification — toute la zone défile */}
        <div className="wayf-selection__auth">
          <ScrollArea resetKey={breadcrumb.length}>
            <div className="wayf-selection__header">
              {breadcrumb.length > 0 && <BackButton onClick={handleBack} />}
              <h1 className="wayf-title" data-testid="wayf-label-choice">
                {t('wayf.choice')}
              </h1>
            </div>
            <div className="wayf-view-container">
              {transitions((style, item) => (
                <animated.div
                  style={style}
                  className={`wayf-view-slide${item.depth === breadcrumb.length ? '' : ' wayf-view-slide--leaving'}`}
                >
                  <ProviderList
                    providers={item.providers}
                    onProviderClick={handleProviderClick}
                    parentIconKey={item.parentIconKey}
                  />
                </animated.div>
              ))}
            </div>
          </ScrollArea>
        </div>

        {/* Pied de page */}
        <div className="wayf-selection__footer">
          <div className="wayf-footer-links">
            <a
              href={t('wayf.link.help.url', { defaultValue: DEFAULT_HELP_URL })}
              className="wayf-help-btn"
              data-testid="wayf-link-help"
              target="_blank"
              rel="noreferrer"
            >
              {t('wayf.link.help.text', { defaultValue: "Besoin d'aide ?" })}
            </a>
            <a
              href={t('auth.charter')}
              className="wayf-legal-link"
              data-testid="wayf-link-cgu"
              target="_blank"
              rel="noreferrer"
            >
              {t('wayf.link.cgu')}
              <IconExternalLink />
            </a>
          </div>
          {edificeLogoClickable ? (
            <a
              href="https://edifice.io/"
              target="_blank"
              className="wayf-edifice-badge"
              data-testid="wayf-link-edifice"
            >
              <img
                src={edificeLogoUrl}
                alt="Édifice"
                className="wayf-edifice-badge__logo"
              />
            </a>
          ) : (
            <div className="wayf-edifice-badge" data-testid="wayf-link-edifice">
              <img
                src={edificeLogoUrl}
                alt="Édifice"
                className="wayf-edifice-badge__logo"
              />
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
