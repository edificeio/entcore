/**
 * Finite list of built-in icon keys available to providers.
 * Extend this const to add more icons (then register them in ProviderButton).
 */
export const WAYF_ICONS = [
  'student',
  'teacher',
  'relative',
  'perseducnat',
  'other',
] as const;

export type WayfIconKey = (typeof WAYF_ICONS)[number];

interface WayfBaseProvider {
  i18n: string;
  /** CSS modifier key — must match a `.wayf-provider-btn--{color}` class */
  color: string;
  icon?: WayfIconKey;
  iconSrc?: string;
}

export interface WayfLeafProvider extends WayfBaseProvider {
  acs: string;
  children?: never;
}

export interface WayfParentProvider extends WayfBaseProvider {
  children: WayfProvider[];
  acs?: never;
}

export type WayfProvider = WayfLeafProvider | WayfParentProvider;

export interface WayfPartner {
  /** Logo asset path, resolved against `/assets/themes/${childTheme}` (e.g. `/img/partners/logo.png`) */
  logo?: string;
  /** Logo URL used as is (e.g. an imported asset), instead of `logo`. */
  logoUrl?: string;
  /** Optional link wrapping the logo */
  url?: string;
}

export interface WayfDomainConfig {
  providers: WayfProvider[];
  partners?: WayfPartner[];
  /** Height (px) of the partner logos. Defaults to the CSS one (40). */
  partnerLogoHeight?: number;
  /** Header logo URL. Defaults to the theme `img/logo-wayf.png`. */
  logoUrl?: string;
  /** Whether the Édifice logo links to edifice.io. Defaults to `true`. */
  edificeLogoClickable?: boolean;
}

export interface WayfConfig {
  'wayf-v2': Record<string, WayfDomainConfig>;
}
