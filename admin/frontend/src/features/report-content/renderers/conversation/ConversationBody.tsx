import {
  ConversationHistoryNodeView,
  ConversationHistoryRenderer,
  Editor,
  type Content,
} from '@edifice.io/react/editor';
import Box from '@mui/material/Box';

export interface ConversationBodyProps {
  content: Content;
}

/** Created once: the read-only editor never changes its extensions. */
const EXTENSIONS = [ConversationHistoryNodeView(ConversationHistoryRenderer)];

/**
 * Body of the message, rendered as in the conversation app (read-only editor).
 * The Edifice CSS is not loaded in the admin: the minimal styles are scoped here.
 * Default export, for `React.lazy`: the editor stays out of the main bundle.
 */
export default function ConversationBody({ content }: ConversationBodyProps) {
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
        variant="ghost"
        extensions={EXTENSIONS}
      />
    </Box>
  );
}
