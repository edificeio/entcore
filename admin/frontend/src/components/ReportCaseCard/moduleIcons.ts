import { type ComponentType, type SVGProps } from 'react';

import { IconMail } from '@edifice.io/react/icons';
import {
  IconActualites,
  IconBlog,
  IconWiki,
} from '@edifice.io/react/icons/apps';

/** Icon of the modules that can report content; other modules get no icon. */
export const MODULE_ICONS: Record<
  string,
  ComponentType<SVGProps<SVGSVGElement>>
> = {
  conversation: IconMail,
  blog: IconBlog,
  news: IconActualites,
  wiki: IconWiki,
};
