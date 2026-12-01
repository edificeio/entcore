import type { WayfDomainConfig } from '~/models/wayf';

const ARENA_ACS =
  'https://extranet.ac-guyane.fr/sso/SSO?SPEntityID=https://wilapa-guyane.com/auth/saml/metadata/idp.xml&TARGET=https://wilapa-guyane.com';

export const guyaneConfig: WayfDomainConfig = {
  providers: [
    {
      i18n: 'wayf.student',
      color: 'student',
      icon: 'student',
      children: [
        {
          i18n: 'wayf.student.ecole',
          color: 'student',
          acs: '/auth/login',
        },
        {
          i18n: 'wayf.student.college-lycee',
          color: 'student',
          acs: '/auth/saml/authn/student',
        },
        {
          i18n: 'wayf.student.agri',
          color: 'student',
          acs: '/auth/login',
        },
      ],
    },
    {
      i18n: 'wayf.relative',
      color: 'relative',
      icon: 'relative',
      children: [
        {
          i18n: 'wayf.relative.ecole',
          color: 'relative',
          acs: '/auth/login',
        },
        {
          i18n: 'wayf.relative.college-lycee',
          color: 'relative',
          acs: '/auth/saml/authn/relative',
        },
        {
          i18n: 'wayf.relative.agri',
          color: 'relative',
          acs: '/auth/login',
        },
      ],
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
      acs: ARENA_ACS,
    },
    {
      i18n: 'wayf.other',
      color: 'other',
      icon: 'other',
      acs: '/auth/login',
    },
  ],
  partners: [
    { logo: '/img/partners/logo-collectivite-guyane.png', url: 'https://www.ctguyane.fr/' },
    { logo: '/img/partners/logo-region-academique-guyane.png', url: 'https://www.ac-guyane.fr/' },
  ],
};
