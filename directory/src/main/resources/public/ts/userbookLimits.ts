// Limites de saisie du userbook, alignées sur le backend :
// UserController#HEALTH_MAX_LENGTH et UserController#HOBBY_VALUES_MAX_LENGTH (COCO-3929).
// Au-delà, PUT /directory/userbook/:id répond 400 et rien n'est enregistré.

/** Nombre max de caractères de la rubrique « Divers » (champ health). */
export const HEALTH_MAX_LENGTH = 1000;
/** Nombre max de caractères de chaque centre d'intérêt (champ hobbies[].values). */
export const HOBBY_VALUES_MAX_LENGTH = 80;

/** Limites exposées aux templates. */
export const USERBOOK_LIMITS = {
	health: HEALTH_MAX_LENGTH,
	hobby: HOBBY_VALUES_MAX_LENGTH
};

export function textLength(value?: string): number {
	return typeof value === 'string' ? value.length : 0;
}

/** Vrai si un champ du userbook dépasse la limite acceptée par le backend. */
export function isUserbookTooLong(user: { health?: string, hobbies?: { values?: string }[] }): boolean {
	if (!user) {
		return false;
	}
	if (textLength(user.health) > HEALTH_MAX_LENGTH) {
		return true;
	}
	return (user.hobbies || []).some(hobby => hobby && textLength(hobby.values) > HOBBY_VALUES_MAX_LENGTH);
}
