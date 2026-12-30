-- Set on the message created by a forward, to tell it apart from a reply: both reference the original through parent_id.
-- The constant default does not rewrite the table. Forwards sent before this migration stay at FALSE, and are listed as replies.
ALTER TABLE conversation.messages ADD COLUMN IF NOT EXISTS is_forward BOOLEAN NOT NULL DEFAULT FALSE;
