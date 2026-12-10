import {
  ConversationHistoryNodeView,
  ConversationHistoryRenderer,
  Editor,
  type Content,
} from '@edifice.io/react/editor';
import Box from '@mui/material/Box';
import { useTranslation } from 'react-i18next';

export interface ConversationBodyProps {
  content: Content;
}

/** i18n namespace of the history toggle rendered by ConversationHistoryRenderer. */
const CONVERSATION_NAMESPACE = 'conversation';

/** Created once: the read-only editor never changes its extensions. */
const EXTENSIONS = [ConversationHistoryNodeView(ConversationHistoryRenderer)];

/**
 * Body of the message, rendered as in the conversation app (read-only editor).
 * The Edifice CSS is not loaded in the admin: the minimal styles are scoped here.
 * Default export, for `React.lazy`: the editor stays out of the main bundle.
 */
export default function ConversationBody({ content }: ConversationBodyProps) {
  // Suspends here, under the lazy boundary, until the conversation translations
  // are loaded. Loaded from inside the editor (history toggle), they suspended
  // its node view again and again and froze the page.
  useTranslation(CONVERSATION_NAMESPACE);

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
        '& td, & th': {
          border: `1px solid ${theme.palette.divider}`,
          p: 1,
        },
        // Quoted history of a reply, folded by its toggle button: mirrors the
        // Edifice CSS so the reported text stays apart from what it quotes
        '& .conversation-history': { height: 0, overflow: 'hidden' },
        '& .conversation-history.show': { height: 'auto' },
        '& .conversation-history-body': {
          ml: 1.5,
          mt: 0.5,
          pl: 2,
          borderLeft: `1px solid ${theme.palette.divider}`,
        },
        '& blockquote': {
          borderLeft: `4px solid ${theme.palette.divider}`,
          pl: 2,
          ml: 0,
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
        extensions={EXTENSIONS}
      />
    </Box>
  );
}
