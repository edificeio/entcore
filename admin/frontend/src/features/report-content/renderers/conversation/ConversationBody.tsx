import { ConversationHistoryNodeView } from '@edifice.io/react/editor';

import { type RichContentBodyComponentProps } from '../rich-content/RichContent';
import RichContentBody from '../rich-content/RichContentBody';

/**
 * History of a reply: everything after a horizontal rule, grouped by the
 * Edifice extension. Without its React view (a toggle folded by default), the
 * history is rendered unfolded: the reported text may hide under the rule, a
 * moderator must see it all. The view only takes a component, any will do.
 * Created once: the read-only editor never changes its extensions.
 */
const EXTENSIONS = [
  ConversationHistoryNodeView(() => null).extend({ addNodeView: null }),
];

/**
 * Body of a message, with the quoted history of a reply.
 * Default export, for `React.lazy`: the editor stays out of the main bundle.
 */
export default function ConversationBody({
  content,
}: RichContentBodyComponentProps) {
  return <RichContentBody content={content} extensions={EXTENSIONS} />;
}
