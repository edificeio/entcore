-- Le plein texte n'est recalculé que si une colonne dont il dépend est écrite.
-- Avant, tout UPDATE le recalculait : marquage orphan, changement d'état ou de date, parent_id vidé par la FK.
DROP TRIGGER IF EXISTS tsvector_update_trigger ON conversation.messages;
CREATE TRIGGER tsvector_update_trigger BEFORE INSERT OR UPDATE OF subject, body, "displayNames", language
ON conversation.messages FOR EACH ROW EXECUTE PROCEDURE conversation.text_searchable_trigger();
