// Userbook input limits, aligned with the backend:
// UserController#HEALTH_MAX_LENGTH and UserController#HOBBY_VALUES_MAX_LENGTH (COCO-3929).
// Beyond them, PUT /directory/userbook/:id answers 400 and nothing is saved.

/** Maximum number of characters of the "Divers" section (health field). */
export const HEALTH_MAX_LENGTH = 1000;
/** Maximum number of characters of each interest (hobbies[].values field). */
export const HOBBY_VALUES_MAX_LENGTH = 80;

/** Limits exposed to the templates. */
export const USERBOOK_LIMITS = {
	health: HEALTH_MAX_LENGTH,
	hobby: HOBBY_VALUES_MAX_LENGTH
};

export function textLength(value?: string): number {
	return typeof value === 'string' ? value.length : 0;
}

/** True when a userbook field exceeds the limit accepted by the backend. */
export function isUserbookTooLong(user: { health?: string, hobbies?: { values?: string }[] }): boolean {
	if (!user) {
		return false;
	}
	if (textLength(user.health) > HEALTH_MAX_LENGTH) {
		return true;
	}
	return (user.hobbies || []).some(hobby => hobby && textLength(hobby.values) > HOBBY_VALUES_MAX_LENGTH);
}
