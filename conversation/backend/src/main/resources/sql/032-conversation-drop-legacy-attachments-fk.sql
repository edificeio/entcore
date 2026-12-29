-- Before PostgreSQL 12, the foreign key to usermessages was named after its first column only : 029 misses it.
-- It must go, as links are no longer written in usermessages : adding an attachment would fail.
ALTER TABLE conversation.usermessagesattachments DROP CONSTRAINT IF EXISTS usermessagesattachments_user_id_fkey;
