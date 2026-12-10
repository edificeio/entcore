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
  metadata: {
    from?: ConversationUser;
    to?: ConversationRecipients;
    cc?: ConversationRecipients;
    cci?: ConversationRecipients;
  };
}

const isObject = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Whether a case body has the shape of a message copy. */
export const isConversationBody = (value: unknown): value is ConversationBody =>
  isObject(value) && isObject(value.body) && isObject(value.metadata);

/** Names of the recipients, users first then groups, empty names left out. */
export const recipientNames = (recipients?: ConversationRecipients): string[] =>
  [
    ...(recipients?.users ?? []).map((user) => user.displayName),
    ...(recipients?.groups ?? []).map(
      (group) => group.displayName ?? group.name,
    ),
  ].filter((name): name is string => !!name);
