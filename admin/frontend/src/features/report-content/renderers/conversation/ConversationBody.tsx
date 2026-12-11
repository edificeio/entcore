import {
  ConversationHistoryNodeView,
  ConversationHistoryRenderer,
} from '@edifice.io/react/editor';

import RichContentBody, {
  type RichContentBodyProps,
} from '../rich-content/RichContentBody';

/** i18n namespace of the history toggle rendered by ConversationHistoryRenderer. */
const CONVERSATION_NAMESPACE = 'conversation';

/** Created once: the read-only editor never changes its extensions. */
const EXTENSIONS = [ConversationHistoryNodeView(ConversationHistoryRenderer)];

/**
 * Body of a message, with the quoted history of a reply as in the conversation app.
 * Default export, for `React.lazy`: the editor stays out of the main bundle.
 */
export default function ConversationBody({ content }: RichContentBodyProps) {
  return (
    <RichContentBody
      content={content}
      extensions={EXTENSIONS}
      namespaces={[CONVERSATION_NAMESPACE]}
    />
  );
}
