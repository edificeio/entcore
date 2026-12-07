package org.entcore.conversation.service.impl;

import io.edifice.moderation.events.ModerationEventBrokerListener;
import io.edifice.moderation.v1.*;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.entcore.common.bus.WorkspaceHelper;
import org.entcore.common.http.request.JsonHttpServerRequest;
import org.entcore.common.sql.Sql;
import org.entcore.common.sql.SqlResult;
import org.entcore.common.storage.Storage;
import org.entcore.common.user.UserInfos;
import org.entcore.common.utils.Config;
import org.entcore.conversation.service.ConversationService;
import org.entcore.conversation.util.EmbeddedDocuments;
import org.entcore.conversation.util.QuotaUtil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Answers the moderation application: can a user see a conversation resource, what version is it, copy it, delete it.
 * Only messages are supported, identified by the path {@code message/<messageId>}.
 * A user can see a message as long as it is in one of their folders, trash included.
 */
public class ModerationBrokerListenerImpl extends ModerationEventBrokerListener {

    private static final Logger log = LoggerFactory.getLogger(ModerationBrokerListenerImpl.class);
    private static final String MESSAGE_PATH_PREFIX = "/conversation/messages/";
    private static final String HAS_RIGHT_QUERY =
            "SELECT EXISTS(SELECT 1 FROM conversation.usermessages_v2 um " +
            "WHERE um.user_id = ?::UUID AND um.message_id = ?::UUID) AS \"hasRight\"";
    /** messages.id is a VARCHAR primary key: compared as text so that the index is used. */
    private static final String VERSIONS_QUERY =
            "SELECT m.id, encode(sha256(convert_to(coalesce(m.body, ''), 'UTF8')), 'hex') AS hash " +
            "FROM conversation.messages m WHERE m.id IN ";

    /** Removes the message from every box, and returns per user the storage to give back. */
    private static final String DELETE_MESSAGE_QUERY =
            "WITH deleted AS (DELETE FROM conversation.usermessages_v2 um WHERE um.message_id = ?::UUID " +
            "RETURNING um.user_id, um.total_quota) " +
            "SELECT user_id::text AS user_id, coalesce(sum(total_quota), 0)::bigint AS total_quota FROM deleted GROUP BY user_id";
    /**
     * Message read without any user box : moderation copies it whoever reported it. Same version as VERSIONS_QUERY,
     * and the fields the conversation formatting of users and groups reads.
     */
    private static final String COPY_QUERY =
            "SELECT m.subject, m.body, m.language, m.\"from\", m.\"fromName\", m.\"to\", m.\"toName\", m.cc, m.\"ccName\", " +
            "m.cci, m.\"cciName\", m.\"displayNames\", " +
            "encode(sha256(convert_to(coalesce(m.body, ''), 'UTF8')), 'hex') AS hash " +
            "FROM conversation.messages m WHERE m.id = ?";
    /** Attachments of the message, whoever's box they are in : their id is the id of the stored file. */
    private static final String ATTACHMENTS_QUERY =
            "SELECT DISTINCT a.id, a.\"contentType\", a.filename FROM conversation.attachments a " +
            "JOIN conversation.usermessagesattachments uma ON uma.attachment_id = a.id WHERE uma.message_id = ?";
    /** Copies are stored under moderation/<caseId>/<fileId>, out of reach of the workspace, and served by moderation. */
    private static final String MODERATION_KEY_PREFIX = "moderation/";
    /** The case id, a UUID on the moderation side, becomes a segment of the storage keys : canonical form only. */
    private static final Pattern CASE_ID = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final String MODERATION_ATTACHMENT_URL = "/moderation/api/v1/attachments/";
    /** Request for the content transformer only : the copy is not a user action, so it is never recorded. */
    private static final String DIRECTORY_ADDRESS = "directory";
    private static final JsonObject TRANSFORM_REQUEST = new JsonObject().put("headers", new JsonObject()
            .put("Host", "localhost").put("X-Forwarded-Proto", "http").put("X-Forwarded-For", "127.0.0.1"));

    private static final String MODERATION_INVALID_REQUEST = "moderation.invalid.request";
    private static final String MODERATION_UNSUPPORTED_RESOURCE = "moderation.unsupported.resource";

    private final Sql sql;
    private final Vertx vertx;
    private final ConversationService conversationService;
    private final Storage storage;
    private final WorkspaceHelper workspaceHelper;

    public ModerationBrokerListenerImpl(Sql sql, ConversationService conversationService, Storage storage,
                                        Vertx vertx, Parameters parameters) {
        super(vertx, parameters);
        this.sql = sql;
        this.vertx = vertx;
        this.conversationService = conversationService;
        this.storage = storage;
        this.workspaceHelper = new WorkspaceHelper(vertx.eventBus(), storage);
    }

    /**
     * Removes the message from the box of every user and gives them back its storage.
     * Fails on a malformed request or an unsupported path; answers {@code ERROR} when the deletion itself fails.
     */
    @Override
    protected Future<DeleteResourceResponse> onDeleteResource(DeleteResourceRequest request) {
        if (request == null || request.getResource() == null || request.getResource().getPath() == null) {
            return Future.failedFuture(MODERATION_INVALID_REQUEST);
        }
        final String path = request.getResource().getPath();
        if (!path.startsWith(MESSAGE_PATH_PREFIX)) {
            return Future.failedFuture(MODERATION_UNSUPPORTED_RESOURCE);
        }
        final String messageId = path.substring(MESSAGE_PATH_PREFIX.length());
        final Promise<DeleteResourceResponse> promise = Promise.promise();

        log.info("Moderation delete message " + messageId);

        sql.prepared(DELETE_MESSAGE_QUERY, new JsonArray().add(messageId), SqlResult.validResultHandler(result -> {
            if (result.isLeft()) {
                log.error(String.format("Moderation delete failed on message %s : %s", messageId, result.left().getValue()));
                promise.complete(new DeleteResourceResponse(ModerationResponseStatus.ERROR));
                return;
            }
            final Map<String, Long> sizes = new HashMap<>();
            for (Object o : result.right().getValue()) {
                final JsonObject row = (JsonObject) o;
                if (row.getLong("total_quota") > 0) {
                    sizes.put(row.getString("user_id"), -row.getLong("total_quota"));
                }
            }
            final int threshold = Config.getConf().getInteger("alertStorage", QuotaUtil.DEFAULT_STORAGE_ALERT_THRESHOLD);
            // The rows are gone : the response does not depend on the storage update, logged by QuotaUtil on failure.
            QuotaUtil.updateUsersQuota(vertx.eventBus(), sizes, threshold)
                    .onComplete(v -> promise.complete(new DeleteResourceResponse(ModerationResponseStatus.OK)));
        }));
        return promise.future();
    }

    /**
     * Fails on a malformed request or an unsupported path; answers {@code false} when the check itself fails.
     */
    @Override
    protected Future<RightsOnResourceResponse> onHasRight(RightsOnResourceRequest request) {
        if (request == null || request.getUserId() == null || request.getResource() == null || request.getResource().getPath() == null ) {
            return Future.failedFuture(MODERATION_INVALID_REQUEST);
        }
        final String path = request.getResource().getPath();
        if (!path.startsWith(MESSAGE_PATH_PREFIX)) {
            return Future.failedFuture(MODERATION_UNSUPPORTED_RESOURCE);
        }
        final String userId = request.getUserId();
        final String messageId = path.substring(MESSAGE_PATH_PREFIX.length());
        log.debug(String.format("Checking moderation right on message %s for user %s", messageId, userId));

        final Promise<RightsOnResourceResponse> promise = Promise.promise();
        sql.prepared(HAS_RIGHT_QUERY, new JsonArray().add(userId).add(messageId), SqlResult.validUniqueResultHandler(result -> {
            if (result.isLeft()) {
                log.error(String.format("Moderation right check failed on message %s for user %s: %s", messageId, userId, result.left().getValue()));
                promise.complete(new RightsOnResourceResponse(false));
            } else {
                promise.complete(new RightsOnResourceResponse(result.right().getValue().getBoolean("hasRight", false)));
            }
        }));
        return promise.future();
    }

    /**
     * Version of each message = SHA-256 of its body. Unknown messages are left out of the response.
     * Fails on a malformed request or when any path is not a message path.
     */
    @Override
    protected Future<ResourcesVersionsResponse> onResourcesVersions(ResourcesVersionsRequest request) {
        if (request == null || request.getResources() == null || request.getResources().isEmpty()) {
            return Future.failedFuture(MODERATION_INVALID_REQUEST);
        }
        final JsonArray messageIds = new JsonArray();
        for (Resource resource : request.getResources()) {
            if (resource == null || resource.getPath() == null || !resource.getPath().startsWith(MESSAGE_PATH_PREFIX)) {
                return Future.failedFuture(MODERATION_UNSUPPORTED_RESOURCE);
            }
            messageIds.add(resource.getPath().substring(MESSAGE_PATH_PREFIX.length()));
        }

        final String query = VERSIONS_QUERY + Sql.listPrepared(messageIds.getList());
        final Promise<ResourcesVersionsResponse> promise = Promise.promise();
        sql.prepared(query, messageIds, SqlResult.validResultHandler(result -> {
            if (result.isLeft()) {
                log.error("Moderation versions lookup failed: " + result.left().getValue());
                promise.fail("moderation.versions.error");
            } else {
                promise.complete(new ResourcesVersionsResponse(result.right().getValue().stream()
                        .map(JsonObject.class::cast)
                        .map(row -> new Resource(MESSAGE_PATH_PREFIX + row.getString("id"), row.getString("hash")))
                        .collect(Collectors.toList())));
            }
        }));
        return promise.future();
    }

    /**
     * Copies a message for moderation : subject, body as tiptap JSON, recipients, its author with their structures, and
     * its files (see {@link #copyFiles}). A senderless message (external application, deleted sender) has no author.
     * Fails on a malformed request, an unsupported path, an unknown message, or when the read, the transformation,
     * the author lookup or the copy of a file fails.
     */
    @Override
    protected Future<CopyResourceResponse> onCopyResource(CopyResourceRequest request) {
        if (request == null || request.getResource() == null || request.getResource().getPath() == null
                || request.getCaseId() == null || !CASE_ID.matcher(request.getCaseId()).matches()) {
            return Future.failedFuture(MODERATION_INVALID_REQUEST);
        }
        final String path = request.getResource().getPath();
        if (!path.startsWith(MESSAGE_PATH_PREFIX)) {
            return Future.failedFuture(MODERATION_UNSUPPORTED_RESOURCE);
        }
        final String messageId = path.substring(MESSAGE_PATH_PREFIX.length());
        log.info("Moderation copy of message " + messageId);

        final Promise<JsonObject> read = Promise.promise();
        sql.prepared(COPY_QUERY, new JsonArray().add(messageId), SqlResult.validUniqueResultHandler(result -> {
            if (result.isLeft()) {
                log.error(String.format("Moderation copy failed reading message %s : %s", messageId, result.left().getValue()));
                read.fail("moderation.copy.error");
            } else if (result.right().getValue().isEmpty()) {
                read.fail("moderation.resource.not.found");
            } else {
                read.complete(result.right().getValue());
            }
        }, "to", "toName", "cc", "ccName", "cci", "cciName", "displayNames"));

        // Formatted as seen by the sender, the only reader who sees every recipient, cci included.
        return read.future()
                .compose(message -> conversationService.formatUsersAndGroups(message, sender(message), message.getString("language", "fr"))
                        .recover(th -> {
                            log.error("Moderation copy failed formatting the recipients of message " + messageId, th);
                            return Future.failedFuture("moderation.copy.error");
                        }))
                .compose(message -> conversationService
                        .transformMessageContent(message.getString("body"), messageId, false, new JsonHttpServerRequest(TRANSFORM_REQUEST.copy()))
                        .recover(th -> {
                            log.error("Moderation copy failed transforming message " + messageId, th);
                            return Future.failedFuture("moderation.copy.error");
                        })
                        .compose(transformed -> {
                            if (transformed == null || transformed.getJsonContent() == null) {
                                log.error("Moderation copy of message " + messageId + " : no content transformer configured");
                                return Future.failedFuture("moderation.copy.error");
                            }
                            final String authorId = message.getJsonObject("from", new JsonObject()).getString("id", "");
                            return loadAuthor(authorId, messageId).compose(author ->
                                    copyFiles(request.getCaseId(), messageId, transformed.getJsonContent()).map(files -> {
                                final Map<String, Object> metadata = new HashMap<>();
                                metadata.put("from", message.getJsonObject("from"));
                                metadata.put("to", message.getJsonObject("to"));
                                metadata.put("cc", message.getJsonObject("cc"));
                                metadata.put("cci", message.getJsonObject("cci"));
                                return new CopyResourceResponse(new Resource(path, message.getString("hash")),
                                        message.getString("subject"), metadata, files.body.getMap(),
                                        files.attachments, structureIds(author),
                                        authorId.isEmpty() ? null : new AuthorBuilder().withUserId(authorId)
                                                .withFirstName(author.getString("firstName"))
                                                .withLastName(author.getString("lastName"))
                                                .withDisplayName(author.getString("displayName"))
                                                .build());
                            }));
                        }));
    }

    /**
     * Copies under {@code moderation/<caseId>/<fileId>} the attachments of the message and the workspace documents its
     * body embeds, and points the body to the moderation URL of the latter. An embedded document no longer in the
     * workspace is left out and keeps its URL. Any other failure fails the copy : moderation can retry it, the keys
     * do not change.
     */
    private Future<CopiedFiles> copyFiles(String caseId, String messageId, JsonObject body) {
        final Future<List<Attachment>> attached = messageAttachments(messageId);
        final Future<Map<String, Attachment>> embedded = embeddedDocuments(EmbeddedDocuments.documentIds(body), messageId);
        return Future.all(attached, embedded).compose(v -> {
            final Map<String, Attachment> files = new LinkedHashMap<>();
            attached.result().forEach(file -> files.put(file.getId(), file));
            embedded.result().values().forEach(file -> files.putIfAbsent(file.getId(), file));
            final Map<String, String> urls = new HashMap<>();
            embedded.result().forEach((documentId, file) -> urls.put(documentId, MODERATION_ATTACHMENT_URL + file.getId()));
            return Future.all(files.keySet().stream()
                            .map(fileId -> copyFile(caseId, messageId, fileId))
                            .collect(Collectors.toList()))
                    .map(copied -> new CopiedFiles(new ArrayList<>(files.values()), EmbeddedDocuments.replaceUrls(body, urls)));
        });
    }

    private Future<List<Attachment>> messageAttachments(String messageId) {
        final Promise<List<Attachment>> promise = Promise.promise();
        sql.prepared(ATTACHMENTS_QUERY, new JsonArray().add(messageId), SqlResult.validResultHandler(result -> {
            if (result.isLeft()) {
                log.error(String.format("Moderation copy failed reading the attachments of message %s : %s", messageId, result.left().getValue()));
                promise.fail("moderation.copy.error");
            } else {
                promise.complete(result.right().getValue().stream()
                        .map(JsonObject.class::cast)
                        .map(row -> new Attachment(row.getString("id"), row.getString("contentType"), false, row.getString("filename")))
                        .collect(Collectors.toList()));
            }
        }));
        return promise.future();
    }

    /** The stored file of each embedded document, by document id, without the documents the workspace no longer has. */
    private Future<Map<String, Attachment>> embeddedDocuments(Collection<String> documentIds, String messageId) {
        final List<String> ids = new ArrayList<>(documentIds);
        final List<Future<Attachment>> files = ids.stream().map(documentId -> embeddedDocument(documentId, messageId))
                .collect(Collectors.toList());
        return Future.all(files).map(v -> {
            final Map<String, Attachment> byDocumentId = new LinkedHashMap<>();
            for (int i = 0; i < ids.size(); i++) {
                if (files.get(i).result() != null) {
                    byDocumentId.put(ids.get(i), files.get(i).result());
                }
            }
            return byDocumentId;
        });
    }

    /** The stored file of the document, named as in the workspace, {@code null} when the workspace no longer has it. */
    private Future<Attachment> embeddedDocument(String documentId, String messageId) {
        final Promise<Attachment> promise = Promise.promise();
        workspaceHelper.getDocument(documentId, event -> {
            if (event.failed() || !"ok".equals(event.result().body().getString("status"))) {
                log.error(String.format("Moderation copy failed loading the document %s embedded in message %s : %s", documentId, messageId,
                        event.failed() ? event.cause().getMessage() : event.result().body().getString("message")));
                promise.fail("moderation.copy.error");
                return;
            }
            final JsonObject document = event.result().body().getJsonObject("result");
            if (document == null || document.getString("file") == null) {
                log.warn(String.format("Moderation copy of message %s : embedded document %s not found, left out", messageId, documentId));
                promise.complete(null);
            } else {
                promise.complete(new Attachment(document.getString("file"),
                        document.getJsonObject("metadata", new JsonObject()).getString("content-type"), true,
                        document.getString("name")));
            }
        });
        return promise.future();
    }

    private Future<Void> copyFile(String caseId, String messageId, String fileId) {
        final Promise<Void> promise = Promise.promise();
        storage.copyFileToKey(fileId, MODERATION_KEY_PREFIX + caseId + "/" + fileId, result -> {
            if ("ok".equals(result.getString("status"))) {
                promise.complete();
            } else {
                log.error(String.format("Moderation copy of message %s failed copying file %s : %s", messageId, fileId, result.getString("message")));
                promise.fail("moderation.copy.error");
            }
        });
        return promise.future();
    }

    /** The files handed over with the copy, and the body pointing to their moderation URL. */
    private static final class CopiedFiles {
        private final List<Attachment> attachments;
        private final JsonObject body;

        private CopiedFiles(List<Attachment> attachments, JsonObject body) {
            this.attachments = attachments;
            this.body = body;
        }
    }

    /**
     * The author as known by the directory, with their structures in {@code structureNodes}, administrative one first.
     * Empty for a senderless message or a user the directory no longer knows.
     */
    private Future<JsonObject> loadAuthor(String authorId, String messageId) {
        if (authorId.isEmpty()) {
            return Future.succeededFuture(new JsonObject());
        }
        final Promise<JsonObject> promise = Promise.promise();
        vertx.eventBus().<JsonObject>request(DIRECTORY_ADDRESS, new JsonObject().put("action", "getUser").put("userId", authorId), event -> {
            if (event.failed() || !"ok".equals(event.result().body().getString("status"))) {
                log.error(String.format("Moderation copy failed loading the author %s of message %s : %s", authorId, messageId,
                        event.failed() ? event.cause().getMessage() : event.result().body().getString("message")));
                promise.fail("moderation.copy.error");
            } else {
                promise.complete(event.result().body().getJsonObject("result", new JsonObject()));
            }
        });
        return promise.future();
    }

    private static List<String> structureIds(JsonObject author) {
        return author.getJsonArray("structureNodes", new JsonArray()).stream()
                .filter(JsonObject.class::isInstance)
                .map(node -> ((JsonObject) node).getString("id"))
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /** The sender as the reader of their own message, with the name stored at sending time. */
    private static UserInfos sender(JsonObject message) {
        final UserInfos sender = new UserInfos();
        sender.setUserId(message.getString("from", ""));
        sender.setUsername(message.getString("fromName"));
        sender.setGroupsIds(Collections.emptyList());
        return sender;
    }
}
