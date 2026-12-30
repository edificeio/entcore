-- Suppression d'un dossier : la cascade cherche les liens par folder_id seul, sans user_id.
-- Déjà créé par la procédure de migration manuelle sur les grosses bases : IF NOT EXISTS le tolère.
CREATE INDEX IF NOT EXISTS idx_um_v2_folder_id ON conversation.usermessages_v2 (folder_id) WHERE folder_id IS NOT NULL;
