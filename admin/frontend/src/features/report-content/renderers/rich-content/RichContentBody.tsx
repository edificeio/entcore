import { useEffect, useRef, useState, type ComponentProps } from 'react';

import { Editor, type Content, type EditorRef } from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import { useTranslation } from 'react-i18next';

import { UnformattedContent } from '../RawContent';
import {
  EDIFICE_CONTENT_PROPS,
  EDIFICE_CONTENT_RESET,
} from './edificeContentProps';

// Limited to EDIFICE_CONTENT_PROPS at build (see vite/plugins/scopeEdificeCss.ts)
import '@edifice.io/bootstrap/dist/index.css';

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
 * It comes with the Edifice CSS, so the content looks as in its application.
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
      {...EDIFICE_CONTENT_PROPS}
      sx={{
        // Doubled specificity: the Edifice CSS comes with this lazy chunk, after
        // the MUI styles
        '&.edifice-content': {
          ...EDIFICE_CONTENT_RESET,
          'overflowWrap': 'anywhere',
          // A wide table scrolls inside the copy instead of widening the page
          '& .tableWrapper': { overflowX: 'auto' },
          '& :has(> .ProseMirror)': { minWidth: 0 },
          // Internal link, a chip (see openLinksInNewTab). Edifice cuts a long title,
          // with no other way to read it
          '& .badge-linker': { maxWidth: '100%', whiteSpace: 'normal' },
          // Quoted history of a conversation reply, everything after a horizontal
          // rule: Edifice hides it until its toggle is used, there is none here
          '& .conversation-history': {
            opacity: 1,
            height: 'auto',
            overflow: 'visible',
            // Look of the unfolded history in Edifice (.conversation-history-body)
            marginLeft: '12px',
            marginTop: '4px',
            paddingLeft: '16px',
            borderLeft: '1px solid #c7c7c7',
          },
          // Inline styles of Edifice, in rem: larger here than in its applications
          '& .node-attachments [data-drag-handle]': {
            padding: '12px !important',
            borderRadius: '8px !important',
          },
          // Its URL was dropped (see sanitizeContent): it would do nothing
          '& .node-attachments a:not([href])': { display: 'none' },
          // Full name of a file: it may cover the download button and must not
          // catch the click
          '& .node-attachments .tooltip': { pointerEvents: 'none' },
        },
      }}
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
