import type { WayfDomainConfig } from '~/models/wayf';

const ARENA_ACS =
  'https://id.ac-nice.fr/sso/SSO?SPEntityID=urn:fi:ent:prod-cd83-aaa:1.0&TARGET=https://moncollege-ent.var.fr';

export const varConfig: WayfDomainConfig = {
  providers: [
    {
      i18n: 'wayf.student',
      color: 'student',
      icon: 'student',
      acs: '/auth/saml/authn/student',
    },
    {
      i18n: 'wayf.relative',
      color: 'relative',
      icon: 'relative',
      acs: '/auth/saml/authn/relative',
    },
    {
      i18n: 'wayf.teacher',
      color: 'teacher',
      icon: 'teacher',
      acs: ARENA_ACS,
    },
    {
      i18n: 'wayf.perseducnat',
      color: 'perseducnat',
      icon: 'perseducnat',
      acs: '/auth/login',
    },
    {
      i18n: 'wayf.other',
      color: 'other',
      icon: 'other',
      acs: '/auth/login',
    },
  ],
  partners: [
    { logo: '/img/partners/logo-var.png', url: 'https://www.var.fr/' },
    { logo: '/img/partners/logo-ac-nice.png', url: 'https://www.ac-nice.fr/' },
    { logo: '/img/partners/logo-region-sud.png', url: 'https://www.maregionsud.fr/' },
    { logo: '/img/partners/logo-ue.png' },
  ],
};
