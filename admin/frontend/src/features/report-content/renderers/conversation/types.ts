import { type Content } from '@edifice.io/react/editor';

/** A user, as the conversation module copies it for moderation. */
export interface ConversationUser {
  id: string;
  displayName?: string | null;
}

/** A group recipient; its name may come as `displayName` or `name`. */
export interface ConversationGroup {
  id: string;
  displayName?: string | null;
  name?: string | null;
}

export interface ConversationRecipients {
  users?: ConversationUser[];
  groups?: ConversationGroup[];
}

/** Copy of a message, as sent by the conversation module (`case.body`). */
export interface ConversationBody {
  /** Tiptap document of the message. */
  body: Content;
  /** Missing or malformed: read as no metadata. */
  metadata?: {
    from?: ConversationUser;
    /** When the message was sent, ISO 8601 in UTC. */
    sendingDate?: string;
    to?: ConversationRecipients;
    cc?: ConversationRecipients;
    cci?: ConversationRecipients;
  };
}

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/**
 * Whether a case body has the shape of a message copy. The body must be a
 * tiptap document: the editor would silently render anything else empty.
 * The metadata (sender, recipients) is optional.
 */
export const isConversationBody = (value: unknown): value is ConversationBody =>
  isObject(value) && isObject(value.body) && value.body.type === 'doc';

/** Metadata of a message copy, empty when missing or malformed. */
export const messageMetadata = (
  body: ConversationBody,
): NonNullable<ConversationBody['metadata']> =>
  isObject(body.metadata) ? body.metadata : {};

/** Items of a list from the copy, which is not typed at runtime. */
const asList = <T>(value: T[] | undefined): T[] =>
  Array.isArray(value) ? value : [];

/** Names of the recipients, users first then groups, empty names left out. */
export const recipientNames = (recipients?: ConversationRecipients): string[] =>
  [
    ...asList(recipients?.users).map((user) => user?.displayName),
    ...asList(recipients?.groups).map(
      (group) => group?.displayName || group?.name,
    ),
  ].filter((name): name is string => typeof name === 'string' && name !== '');
