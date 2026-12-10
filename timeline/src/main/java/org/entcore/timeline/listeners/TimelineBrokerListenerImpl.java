package org.entcore.timeline.listeners;

import io.vertx.core.*;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.core.shareddata.AsyncMap;
import io.edifice.timeline.events.TimelineBrokerListener;
import io.edifice.timeline.v1.*;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.entcore.common.notification.TimelineHelper;
import org.entcore.common.user.UserInfos;
import org.entcore.common.utils.MapFactory;
import org.entcore.timeline.events.TimelineEventStore;
import org.entcore.timeline.util.TimelineBrokerValidator;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Implementation of TimelineBrokerListener that handles notification registration and sending.
 * The generated DTOs have no defaults: the ones of the previous broker contract are applied here.
 */
public class TimelineBrokerListenerImpl extends TimelineBrokerListener {

    private static final Logger log = LoggerFactory.getLogger(TimelineBrokerListenerImpl.class);
    private static final String NOTIFICATIONS_MAP = "notificationsMap";

    // Error codes
    private static final String ERR_INVALID_REQUEST = "timeline.notification.register.invalid";
    private static final String ERR_MAP_ACCESS = "timeline.notification.register.map.error";
    private static final String ERR_REGISTRATION = "timeline.notification.register.error";
    private static final String ERR_SEND_INVALID = "timeline.notification.send.invalid";
    private static final String ERR_SEND_ERROR = "timeline.notification.send.error";
    private static final String ERR_I18N_INVALID = "timeline.i18n.register.invalid";
    private static final String ERR_I18N_REGISTER = "timeline.i18n.register.error";
    private static final String ERR_MODERATION_DELETE = "timeline.notification.moderation.delete.error";

    private static final String DEFAULT_APP_ADDRESS = "/";
    private static final Frequency DEFAULT_FREQUENCY = Frequency.WEEKLY;
    private static final Restriction DEFAULT_RESTRICTION = Restriction.NONE;

    private final Vertx vertx;
    private final TimelineHelper timelineHelper;
    private final TimelineEventStore store;

    public TimelineBrokerListenerImpl(Vertx vertx, TimelineEventStore store) {
        super(vertx);
        this.vertx = vertx;
        this.timelineHelper = new TimelineHelper(vertx, vertx.eventBus(), new JsonObject());
        this.store = store;
    }

    @Override
    protected Future<DeleteByModerationNotificationResponse> onDeleteByModerationNotification(DeleteByModerationNotificationRequest deleteByModerationNotificationRequest) {
        Promise<DeleteByModerationNotificationResponse> responsePromise = Promise.promise();
        store.deleteByModerationUri(deleteByModerationNotificationRequest.getModerationUri(), h -> {
            if ("ok".equals(h.getString("status"))) {
                responsePromise.complete(new DeleteByModerationNotificationResponse(h.getInteger("number", 0)));
            } else {
                log.error(ERR_MODERATION_DELETE + ": " + h.getString("message"));
                responsePromise.fail(ERR_MODERATION_DELETE);
            }
        });
        return responsePromise.future();
    }

    @Override
    protected Future<RegisterNotificationResponse> onRegisterNotification(RegisterNotificationRequest request) {
        // Create a list with a single notification and use the batch method
        return onRegisterNotifications(new RegisterNotificationBatchRequest(Collections.singletonList(request)));
    }

    @Override
    protected Future<RegisterNotificationResponse> onRegisterNotifications(RegisterNotificationBatchRequest batchRequest) {
        // Validate the batch request
        if (!TimelineBrokerValidator.isValid(batchRequest)) {
            log.error(ERR_INVALID_REQUEST + ": Batch request is null or empty");
            return Future.failedFuture(ERR_INVALID_REQUEST);
        }

        final List<RegisterNotificationRequest> requests = batchRequest.getNotifications();

        // Validate all individual requests
        final List<String> invalidRequests = requests.stream()
                .filter(req -> !TimelineBrokerValidator.isValid(req))
                .map(req -> req == null ? "null" : req.getType() + "." + req.getEventType())
                .collect(Collectors.toList());

        if (!invalidRequests.isEmpty()) {
            log.error(ERR_INVALID_REQUEST + ": " + String.join(", ", invalidRequests));
            return Future.failedFuture(ERR_INVALID_REQUEST);
        }

        final Promise<RegisterNotificationResponse> promise = Promise.promise();

        MapFactory.getClusterMap(NOTIFICATIONS_MAP, vertx, (final AsyncMap<String, String> notificationsMap) -> {
            if (notificationsMap == null) {
                log.error(ERR_MAP_ACCESS + ": Failed to access notifications map");
                promise.fail(ERR_MAP_ACCESS);
                return;
            }

            // Process each notification
            final List<Future> registrationFutures = registerNotificationsInMap(requests, notificationsMap);
            // Wait for all registrations to complete
            CompositeFuture.join(registrationFutures).onComplete(ar -> {
                if (ar.succeeded()) {
                    promise.complete(new RegisterNotificationResponse(requests.size()));
                } else {
                    log.error(ERR_REGISTRATION + ": " + ar.cause().getMessage());
                    promise.fail(ERR_REGISTRATION);
                }
            });
        });

        return promise.future();
    }

    @Override
    protected Future<SendNotificationResponse> onSendNotification(final SendNotificationRequest request) {
        if (!TimelineBrokerValidator.isValid(request)) {
            log.error(ERR_SEND_INVALID + ": Missing required fields");
            return Future.failedFuture(ERR_SEND_INVALID);
        }

        try {
            // Prepare request with HTTP headers
            final JsonHttpServerRequest jsonRequest = createHttpRequest(request.getHeaders());

            // Create sender user info
            final UserInfos sender = createSender(request.getSenderId(), request.getSenderName());

            // Process recipients
            final List<String> recipients = processRecipients(request.getRecipientIds(), sender.getUserId());
            if (recipients.isEmpty()) {
                log.warn("No recipients for notification: " + request.getNotificationName());
                return Future.succeededFuture(new SendNotificationResponse(0));
            }

            // Prepare notification parameters
            final JsonObject params = prepareNotificationParams(request);

            // Convert NotificationPreview to JsonObject if provided
            final JsonObject previewJson = request.getPreview() != null ? toJson(request.getPreview()) : null;

            final Promise<SendNotificationResponse> promise = Promise.promise();

            // Send notification using the Future-returning method
            timelineHelper.notifyTimeline(
                    jsonRequest,
                    request.getNotificationName(),
                    sender,
                    recipients,
                    request.getResourceId(),
                    request.getSubResourceId(),
                    params,
                    request.isDisableAntiFlood(),
                    previewJson
            ).onSuccess(result -> {
                log.debug("Successfully sent notification: " + request.getNotificationName() + " to " + recipients.size() + " recipients");
                promise.complete(new SendNotificationResponse(recipients.size()));
            }).onFailure(err -> {
                log.error(ERR_SEND_ERROR + ": " + err.getMessage(), err.getCause());
                promise.fail(ERR_SEND_ERROR);
            });

            return promise.future();
        } catch (Exception e) {
            log.error(ERR_SEND_ERROR + ": " + e.getMessage(), e);
            return Future.failedFuture(ERR_SEND_ERROR);
        }
    }

    @Override
    protected Future<RegisterTimelineI18nResponse> onRegisterTimelineI18n(RegisterTimelineI18nRequest request) {
        if (!TimelineBrokerValidator.isValid(request)) {
            log.error(ERR_I18N_INVALID + ": Request is null or invalid");
            return Future.failedFuture(ERR_I18N_INVALID);
        }

        final String application = request.getApplication();
        final Map<String, Map<String, String>> translationsByLanguage = request.getTranslationsByLanguage();

        // Convert Map<String, Map<String, String>> to Map<String, JsonObject>
        final Map<String, JsonObject> i18ns = new HashMap<>();
        int keysCount = 0;

        for (Map.Entry<String, Map<String, String>> entry : translationsByLanguage.entrySet()) {
            // Strip .json extension if present ("fr.json" -> "fr")
            String langKey = entry.getKey();
            if (langKey.endsWith(".json")) {
                langKey = langKey.substring(0, langKey.lastIndexOf(".json"));
            }

            final JsonObject jsonTranslations = new JsonObject();
            final Map<String, String> translations = entry.getValue();
            if (translations != null && !translations.isEmpty()) {
                translations.forEach(jsonTranslations::put);
                keysCount += translations.size();
            }
            i18ns.put(langKey, jsonTranslations);
        }

        final int totalKeys = keysCount;
        final int langsCount = i18ns.size();

        log.info("Registering timeline i18n for application: " + application + " (" + langsCount + " languages, " + totalKeys + " keys)");

        // Use the static method from TimelineHelper
        return TimelineHelper.appendTimelineEventsI18n(vertx, i18ns)
                .map(v -> {
                    log.info("Successfully registered timeline i18n for application: " + application);
                    return new RegisterTimelineI18nResponse(application, langsCount, totalKeys);
                })
                .onFailure(err -> {
                    log.error(ERR_I18N_REGISTER + ": " + err.getMessage(), err);
                });
    }

    /**
     * Registers individual notifications in the provided map
     *
     * @param requests         List of notification requests to register
     * @param notificationsMap Map to store notifications in
     * @return List of futures representing individual registration operations
     */
    private List<Future> registerNotificationsInMap(List<RegisterNotificationRequest> requests,
                                                    AsyncMap<String, String> notificationsMap) {
        final List<Future> registrationFutures = new ArrayList<>();
        for (RegisterNotificationRequest request : requests) {
            final String notificationName = (request.getType() + "." + request.getEventType()).toLowerCase();
            final JsonObject notification = createNotificationObject(request);

            final Promise<Void> registrationPromise = Promise.promise();
            registrationFutures.add(registrationPromise.future());

            notificationsMap.put(notificationName, notification.encode(), ar -> {
                if (ar.succeeded()) {
                    log.info("Successfully registered notification: " + notificationName);
                    registrationPromise.complete();
                } else {
                    log.error(ERR_REGISTRATION + ": " + notificationName + " - " + ar.cause().getMessage());
                    registrationPromise.fail(ERR_REGISTRATION);
                }
            });
        }
        return registrationFutures;
    }

    /**
     * Creates a notification object from a request DTO
     *
     * @param request Notification request
     * @return JsonObject containing notification configuration
     */
    private JsonObject createNotificationObject(RegisterNotificationRequest request) {
        return new JsonObject()
                .put("type", request.getType().toUpperCase())
                .put("event-type", request.getEventType().toUpperCase())
                .put("app-name", request.getType())
                .put("app-address", request.getAppAddress() != null ? request.getAppAddress() : DEFAULT_APP_ADDRESS)
                .put("template", request.getTemplate())
                .put("defaultFrequency", (request.getDefaultFrequency() != null ? request.getDefaultFrequency() : DEFAULT_FREQUENCY).name())
                .put("restriction", (request.getRestriction() != null ? request.getRestriction() : DEFAULT_RESTRICTION).name())
                .put("push-notif", request.isPushNotif());
    }

    private static JsonObject toJson(final NotificationPreview preview) {
        final JsonObject json = new JsonObject();
        if (preview.getText() != null) {
            json.put("text", preview.getText());
        }
        if (preview.getImages() != null && !preview.getImages().isEmpty()) {
            json.put("images", new JsonArray(preview.getImages()));
        }
        return json;
    }

    /**
     * Prepares notification parameters from the request
     *
     * @param request Notification request
     * @return JsonObject containing notification parameters
     */
    private JsonObject prepareNotificationParams(final SendNotificationRequest request) {
        final JsonObject params = new JsonObject();

        // Add all parameters from the request
        if (request.getParams() != null) {
            for (final Map.Entry<String, String> param : request.getParams().entrySet()) {
                params.put(param.getKey(), param.getValue());
            }
        }

        // Add resourceName if available
        if (request.getResourceName() != null && !request.getResourceName().isEmpty()) {
            params.put("resourceName", request.getResourceName());
        }

        // Add resource URI if available
        if (request.getResourceUri() != null) {
            params.put("resourceUri", request.getResourceUri());
        }

        // Add publish date if provided: an absent date is read as 0 by the generated DTO
        if (request.getPublishDate() > 0) {
            params.put("timeline-publish-date", request.getPublishDate());
        }

        // Add push notification parameters if available
        if (request.getPushNotif() != null) {
            params.put("pushNotif", new JsonObject()
                    .put("title", request.getPushNotif().getTitle())
                    .put("body", request.getPushNotif().getBody()));
        }

        // Add mail notification flag if needed
        if (request.isDisableMailNotification()) {
            params.put("disableMailNotification", true);
        }

        // Add sender ID if available
        if(request.getSenderId() != null) {
            params.put("senderId", request.getSenderId());
        }

        // Add sender name if available
        if(request.getSenderName() != null) {
            params.put("senderName", request.getSenderName());
        }

        return params;
    }

    /**
     * Creates an HTTP request object with the specified headers
     *
     * @param headerMap Map of HTTP headers to include in the request
     * @return A JsonHttpServerRequest with the specified headers
     */
    private JsonHttpServerRequest createHttpRequest(final Map<String, String> headerMap) {
        final JsonObject httpRequest = new JsonObject();
        final MultiMap headers = MultiMap.caseInsensitiveMultiMap();

        if (headerMap != null && !headerMap.isEmpty()) {
            for (final Map.Entry<String, String> header : headerMap.entrySet()) {
                headers.add(header.getKey(), header.getValue());
            }
        }

        return new JsonHttpServerRequest(httpRequest, headers);
    }

    /**
     * Creates a UserInfos object representing the sender
     *
     * @param userId   ID of the sender
     * @param username Username of the sender
     * @return UserInfos object for the sender
     */
    private UserInfos createSender(String userId, String username) {
        final UserInfos sender = new UserInfos();
        sender.setUserId(userId);
        sender.setUsername(username);
        return sender;
    }

    /**
     * Processes the list of recipient IDs, removing the sender if present
     *
     * @param recipientIds List of recipient IDs
     * @param senderId     ID of the sender
     * @return Processed list of recipients
     */
    private List<String> processRecipients(List<String> recipientIds, String senderId) {
        if (recipientIds == null) {
            return Collections.emptyList();
        }

        final List<String> recipients = new ArrayList<>(recipientIds);
        recipients.remove(senderId); // Remove sender to avoid self-notification
        return recipients;
    }
}