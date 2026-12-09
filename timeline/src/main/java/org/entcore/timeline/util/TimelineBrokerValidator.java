package org.entcore.timeline.util;

import io.edifice.timeline.v1.RegisterNotificationBatchRequest;
import io.edifice.timeline.v1.RegisterNotificationRequest;
import io.edifice.timeline.v1.RegisterTimelineI18nRequest;
import io.edifice.timeline.v1.SendNotificationRequest;

/**
 * Validation rules of the timeline broker requests. The generated DTOs carry none: these are the rules of the
 * previous broker contract (org.entcore.broker.api.dto.timeline), kept as they were.
 */
public final class TimelineBrokerValidator {

    private TimelineBrokerValidator() {
    }

    public static boolean isValid(final RegisterNotificationRequest request) {
        return request != null
                && notEmpty(request.getType())
                && notEmpty(request.getEventType())
                && notEmpty(request.getTemplate());
    }

    /** Only checks that the batch has notifications: each one is checked with {@link #isValid(RegisterNotificationRequest)}. */
    public static boolean isValid(final RegisterNotificationBatchRequest request) {
        return request != null && request.getNotifications() != null && !request.getNotifications().isEmpty();
    }

    public static boolean isValid(final SendNotificationRequest request) {
        return request != null
                && request.getNotificationName() != null
                && request.getRecipientIds() != null
                && !request.getRecipientIds().isEmpty();
    }

    public static boolean isValid(final RegisterTimelineI18nRequest request) {
        return request != null
                && notEmpty(request.getApplication())
                && request.getTranslationsByLanguage() != null
                && !request.getTranslationsByLanguage().isEmpty();
    }

    private static boolean notEmpty(final String value) {
        return value != null && !value.isEmpty();
    }
}
