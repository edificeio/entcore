import { type ComponentType } from 'react';

import { ConversationContent } from './conversation';
import { type ContentRendererProps } from './types';

export * from './RawContent';
export * from './types';

/**
 * Renderer of the content copy, by module of the reported content.
 * To support a new module: add a folder next to this file and register it here.
 * Modules missing from this table get the raw copy (`RawContent`).
 */
export const CONTENT_RENDERERS: Record<
  string,
  ComponentType<ContentRendererProps>
> = {
  conversation: ConversationContent,
};
