import { useEffect, useRef, useState, type ComponentProps } from 'react';

import { Editor, type Content, type EditorRef } from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import { useTranslation } from 'react-i18next';

import { embeddedAttachmentStyles } from '../attachments/attachmentStyles';
import { UnformattedContent } from '../RawContent';

export interface RichContentBodyProps {
  /** Tiptap document of the copy. */
  content: Content;
  /** Editor extensions of the module (node views…). Create them once, at module level. */
  extensions?: ComponentProps<typeof Editor>['extensions'];
  /** i18n namespaces read by these extensions, loaded before the editor mounts. */
  namespaces?: string[];
}

/** Node types that may be empty without the copy being unreadable. */
const BLANK_TYPES = new Set(['doc', 'paragraph', 'hardBreak']);

/** Whether a tiptap document holds something to show (text, media…). */
const hasVisibleContent = (node: unknown): boolean => {
  if (typeof node !== 'object' || node === null) return false;
  const { type, text, content } = node as {
    type?: unknown;
    text?: unknown;
    content?: unknown;
  };
  if (type === 'text') return typeof text === 'string' && text.trim() !== '';
  if (typeof type === 'string' && !BLANK_TYPES.has(type)) return true;
  return Array.isArray(content) && content.some(hasVisibleContent);
};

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

  // tiptap does not throw on a document it cannot read (node unknown to this
  // editor…): it warns and renders it empty. A moderator would then believe
  // the reported content was empty.
  const editorRef = useRef<EditorRef>(null);
  const [unreadable, setUnreadable] = useState(false);
  useEffect(() => {
    setUnreadable(
      Boolean(editorRef.current?.isEmpty) && hasVisibleContent(content),
    );
  }, [content]);

  if (unreadable) {
    return <UnformattedContent value={content} />;
  }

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
        // Quoted history of a conversation reply, everything after a horizontal
        // rule: shown unfolded, apart from the text above it
        '& .conversation-history': {
          ml: 1.5,
          mt: 1,
          pl: 2,
          borderLeft: `1px solid ${theme.palette.divider}`,
        },
        ...embeddedAttachmentStyles,
      })}
    >
      <Editor
        ref={editorRef}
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
