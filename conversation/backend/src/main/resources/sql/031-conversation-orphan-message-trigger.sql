-- Flags a message as orphan once its last usermessages_v2 link is deleted.
-- Kept out of 029, which is also delivered on 7.1.x where the orphan column (024-conversation-orphan-flag) does not exist.
CREATE OR REPLACE FUNCTION conversation.flagOrphanMessage() RETURNS TRIGGER AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM conversation.usermessages_v2 WHERE message_id = OLD.message_id) THEN
        UPDATE conversation.messages SET orphan = TRUE WHERE id = OLD.message_id::TEXT;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS flagOrphanMessage_trigger ON conversation.usermessages;
DROP TRIGGER IF EXISTS flagOrphanMessage_trigger ON conversation.usermessages_v2;
CREATE TRIGGER flagOrphanMessage_trigger
    AFTER DELETE ON conversation.usermessages_v2
    FOR EACH ROW EXECUTE PROCEDURE conversation.flagOrphanMessage();
