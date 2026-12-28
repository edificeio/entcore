-- Set on the message created by a forward, to tell it apart from a reply: both reference the original through parent_id.
-- Nullable without default, NULL meaning "not a forward": existing rows are left untouched.
ALTER TABLE conversation.messages ADD COLUMN IF NOT EXISTS forwarded BOOLEAN;
