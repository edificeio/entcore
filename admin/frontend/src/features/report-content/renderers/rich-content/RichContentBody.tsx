import { type ComponentProps } from 'react';

import { Editor, type Content } from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import { useTranslation } from 'react-i18next';

export interface RichContentBodyProps {
  /** Tiptap document of the copy. */
  content: Content;
  /** Editor extensions of the module (node views…). Create them once, at module level. */
  extensions?: ComponentProps<typeof Editor>['extensions'];
  /** i18n namespaces read by these extensions, loaded before the editor mounts. */
  namespaces?: string[];
}

/**
 * Read-only Edifice editor rendering the copy of a rich content.
 * Imports the editor: only load it through `React.lazy` (see `RichContent`),
 * so the editor stays out of the main bundle.
 * The Edifice CSS is not loaded in the admin: the minimal styles are scoped here.
 */
export default function RichContentBody({
  content,
  extensions,
  namespaces,
}: RichContentBodyProps) {
  // Suspends here, under the lazy boundary, until the translations of the
  // extensions are loaded. Loaded from a node view inside the editor, they
  // suspended it again and again and froze the page.
  useTranslation(namespaces);

  return (
    <Box
      data-testid="reports-content-body"
      sx={(theme) => ({
        ...theme.typography.body1,
        'overflowWrap': 'anywhere',
        '& .ProseMirror': { outline: 'none' },
        '& p': { m: 0, mb: 1 },
        '& img, & video': { maxWidth: '100%', height: 'auto' },
        '& ul, & ol': { pl: 3 },
        '& table': { borderCollapse: 'collapse', maxWidth: '100%' },
        // A wide table scrolls inside the copy instead of widening the page
        '& .tableWrapper': { overflowX: 'auto' },
        '& td, & th': {
          border: `1px solid ${theme.palette.divider}`,
          p: 1,
        },
        '& blockquote': {
          borderLeft: `4px solid ${theme.palette.divider}`,
          pl: 2,
          ml: 0,
        },
        // Quoted history of a conversation reply (Edifice editor node), folded
        // by its toggle button: mirrors the Edifice CSS so the reported text
        // stays apart from what it quotes
        // (hidden from assistive technologies and the keyboard too while folded)
        '& .conversation-history': {
          height: 0,
          overflow: 'hidden',
          visibility: 'hidden',
        },
        '& .conversation-history.show': {
          height: 'auto',
          visibility: 'visible',
        },
        '& .conversation-history-body': {
          ml: 1.5,
          mt: 0.5,
          pl: 2,
          borderLeft: `1px solid ${theme.palette.divider}`,
        },
      })}
    >
      <Editor
        id="reports-content-body"
        content={content}
        mode="read"
        // The default focus="start" scrolls the page to the body once loaded
        focus={false}
        variant="ghost"
        extensions={extensions}
      />
    </Box>
  );
}
