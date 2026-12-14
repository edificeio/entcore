package org.entcore.conversation.service.impl;

import io.edifice.moderation.events.ModerationEventBrokerListener;
import fr.wseduc.transformer.IContentTransformerClient;
import fr.wseduc.transformer.to.ContentTransformerResponse;
import io.edifice.moderation.v1.Attachment;
import io.edifice.moderation.v1.CopyResourceRequest;
import io.edifice.moderation.v1.DeleteResourceRequest;
import io.edifice.moderation.v1.ModerationResponseStatus;
import io.edifice.moderation.v1.Resource;
import io.edifice.moderation.v1.ResourcesVersionsRequest;
import io.edifice.moderation.v1.ResourcesVersionsResponse;
import io.edifice.moderation.v1.RightsOnResourceRequest;
import org.entcore.common.editor.IContentTransformerEventRecorder;
import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;
import org.entcore.common.utils.Config;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

/**
 * Moderation rights check on conversation messages, against the real schema so that the query itself is covered.
 */
@RunWith(VertxUnitRunner.class)
public class ModerationBrokerListenerImplTest {

    private static final TestHelper test = TestHelper.helper();
    private static final String SCHEMA = "conversation";
    private static final String OWNER = "dddddddd-0000-0000-0000-000000000001";
    private static final String STRANGER = "dddddddd-0000-0000-0000-000000000002";
    private static final String MESSAGE = "eeeeeeee-0000-0000-0000-000000000001";
    private static final String OTHER_MESSAGE = "eeeeeeee-0000-0000-0000-000000000002";
    private static final String UNKNOWN_MESSAGE = "eeeeeeee-0000-0000-0000-000000000003";
    private static final String DELETED_MESSAGE = "eeeeeeee-0000-0000-0000-000000000004";
    private static final String KEPT_MESSAGE = "eeeeeeee-0000-0000-0000-000000000005";
    private static final String COPIED_MESSAGE = "eeeeeeee-0000-0000-0000-000000000006";
    private static final String UNTRANSFORMABLE_MESSAGE = "eeeeeeee-0000-0000-0000-000000000007";
    private static final String COPIED_BODY = "<p>Reported content</p>";
    private static final String SENDERLESS_MESSAGE = "eeeeeeee-0000-0000-0000-000000000008";
    private static final String HIDDEN_RECIPIENT = "dddddddd-0000-0000-0000-000000000003";
    private static final String GROUP = "group-1";
    /** Sender the fake directory fails to load. */
    private static final String UNREACHABLE_AUTHOR = "dddddddd-0000-0000-0000-000000000004";
    private static final String UNREACHABLE_AUTHOR_MESSAGE = "eeeeeeee-0000-0000-0000-000000000009";
    private static final String ADMINISTRATIVE_STRUCTURE = "ffffffff-0000-0000-0000-000000000001";
    private static final String OTHER_STRUCTURE = "ffffffff-0000-0000-0000-000000000002";
    /** Body the fake content transformer refuses. */
    private static final String UNTRANSFORMABLE_BODY = "<p>boom</p>";
    private static final String BODY = "<p>Bonjour é</p>";
    private static final String OTHER_BODY = "<p>Other</p>";
    private static final String CASE = "cccccccc-0000-0000-0000-000000000001";
    /** Storage prefix chosen by moderation for the copies of the case. */
    private static final String DESTINATION = "moderation/" + CASE;
    private static final String FILES_MESSAGE = "eeeeeeee-0000-0000-0000-000000000010";
    private static final String UNCOPYABLE_MESSAGE = "eeeeeeee-0000-0000-0000-000000000011";
    private static final String ATTACHMENT = "aaaaaaaa-0000-0000-0000-000000000001";
    /** Attachment the fake storage fails to copy. */
    private static final String UNCOPYABLE_ATTACHMENT = "aaaaaaaa-0000-0000-0000-000000000002";
    private static final String DOCUMENT = "bbbbbbbb-0000-0000-0000-000000000001";
    private static final String DOCUMENT_FILE = "bbbbbbbb-0000-0000-0000-00000000f001";
    /** Embedded document the workspace no longer has. */
    private static final String MISSING_DOCUMENT = "bbbbbbbb-0000-0000-0000-000000000002";
    /** Body the fake content transformer turns into {@link #FILES_JSON}. */
    private static final String FILES_BODY = "<p>files</p>";
    private static final JsonObject FILES_JSON = new JsonObject().put("type", "doc").put("content", new JsonArray()
            .add(new JsonObject().put("type", "image").put("attrs", new JsonObject().put("src", "/workspace/document/" + DOCUMENT)))
            .add(new JsonObject().put("type", "image").put("attrs", new JsonObject().put("src", "/workspace/document/" + MISSING_DOCUMENT))));

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static ModerationBrokerListenerImpl listener;
    /** Storage given back per user, as received by the fake workspace quota service. */
    private static final Map<String, Long> released = new ConcurrentHashMap<>();
    /** Destination key of each file copied by the fake storage, by file id. */
    private static final Map<String, String> copies = new ConcurrentHashMap<>();

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
        Config.getInstance().setConfig(new JsonObject());
        test.vertx().eventBus().<JsonObject>consumer("org.entcore.workspace.quota", message -> {
            final JsonArray rows = new JsonArray();
            for (Object o : message.body().getJsonArray("users")) {
                final JsonObject user = (JsonObject) o;
                released.merge(user.getString("userId"), user.getLong("size"), Long::sum);
                rows.add(new JsonObject().put("userId", user.getString("userId")).put("storage", 0L).put("notify", false));
            }
            message.reply(new JsonObject().put("status", "ok").put("results", rows));
        });
        // Not started : the tests call the handler directly, without the event bus nor the broker.
        // The directory completes users and groups : faked with the details the formatting reads.
        test.vertx().eventBus().<JsonObject>consumer("directory", message -> {
            if ("getUser".equals(message.body().getString("action"))) {
                final String userId = message.body().getString("userId");
                if (UNREACHABLE_AUTHOR.equals(userId)) {
                    message.reply(new JsonObject().put("status", "error").put("message", "directory down"));
                } else if (OWNER.equals(userId)) {
                    message.reply(new JsonObject().put("status", "ok").put("result", new JsonObject()
                            .put("id", OWNER).put("firstName", "Owner").put("lastName", "Name")
                            .put("structureNodes", new JsonArray()
                                    .add(new JsonObject().put("id", ADMINISTRATIVE_STRUCTURE).put("name", "Main school"))
                                    .add(new JsonObject().put("id", OTHER_STRUCTURE).put("name", "Other school")))));
                } else {
                    message.reply(new JsonObject().put("status", "ok").put("result", new JsonObject()));
                }
                return;
            }
            final JsonArray result = new JsonArray();
            if ("list-users".equals(message.body().getString("action"))) {
                result.add(new JsonObject().put("id", STRANGER).put("type", "Student"));
            } else if ("getGroupsInfos".equals(message.body().getString("action"))) {
                result.add(new JsonObject().put("id", GROUP).put("nbUsers", 12).put("type", "ProfileGroup").put("subType", "StructureGroup"));
            }
            message.reply(new JsonObject().put("status", "ok").put("result", result));
        });
        // The workspace knows only DOCUMENT : findOne answers without result for an unknown one.
        test.vertx().eventBus().<JsonObject>consumer("org.entcore.workspace", message -> {
            final JsonObject reply = new JsonObject().put("status", "ok");
            if ("getDocument".equals(message.body().getString("action")) && DOCUMENT.equals(message.body().getString("id"))) {
                reply.put("result", new JsonObject().put("_id", DOCUMENT).put("file", DOCUMENT_FILE).put("name", "drawing.png")
                        .put("metadata", new JsonObject().put("content-type", "image/png")));
            }
            message.reply(reply);
        });
        // The transformer is external : faked, it hands back the HTML it received as the tiptap JSON.
        final IContentTransformerClient transformer = request -> UNTRANSFORMABLE_BODY.equals(request.getHtmlContent())
                ? Future.failedFuture("transformer down")
                : Future.succeededFuture(new ContentTransformerResponse(1, null, FILES_BODY.equals(request.getHtmlContent())
                        ? FILES_JSON.copy().getMap()
                        : new JsonObject().put("type", "doc").put("from", request.getHtmlContent()).getMap(), null, request.getHtmlContent(), null));
        // S3 is covered by edifice-entcore-libs : only the server-side copy is faked here.
        final Storage storage = (Storage) Proxy.newProxyInstance(Storage.class.getClassLoader(), new Class<?>[]{Storage.class},
                (proxy, method, args) -> {
                    if (!"copyFileToKey".equals(method.getName())) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    if (UNCOPYABLE_ATTACHMENT.equals(args[0])) {
                        return Future.failedFuture("Not Found");
                    }
                    copies.put((String) args[0], (String) args[1]);
                    return Future.succeededFuture(args[1]);
                });
        final SqlConversationService conversationService = new SqlConversationService(test.vertx(), SCHEMA, transformer,
                IContentTransformerEventRecorder.noop);
        listener = new ModerationBrokerListenerImpl(Sql.getInstance(), conversationService, storage, test.vertx(),
                ModerationEventBrokerListener.Parameters.builder().application("conversation").build());
    }

    /** Sql is only ready once the class setup has completed, hence an idempotent seed before each test. */
    @Before
    public void seed(TestContext context) {
        final Async async = context.async();
        raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id) SELECT '" + OWNER + "', '" + MESSAGE + "' "
                + "WHERE NOT EXISTS (SELECT 1 FROM conversation.usermessages_v2 WHERE user_id = '" + OWNER + "')")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + MESSAGE + "', '" + BODY + "', '" + OWNER + "', '[]', 'SENT', 1), "
                + "('" + OTHER_MESSAGE + "', '" + OTHER_BODY + "', '" + OWNER + "', '[]', 'SENT', 1) "
                + "ON CONFLICT (id) DO NOTHING"))
            .onSuccess(v -> async.complete())
            .onFailure(context::fail);
    }

    private static Future<Void> raw(String query) {
        final Promise<Void> promise = Promise.promise();
        Sql.getInstance().raw(query, result -> {
            if ("ok".equals(result.body().getString("status"))) {
                promise.complete();
            } else {
                promise.fail(result.body().getString("message", "sql error"));
            }
        });
        return promise.future();
    }

    private static RightsOnResourceRequest request(String userId, String path) {
        return new RightsOnResourceRequest(userId, new Resource(path, null));
    }

    @Test
    public void userWithTheMessageShouldHaveRight(TestContext context) {
        listener.onHasRight(request(OWNER, "/conversation/messages/" + MESSAGE))
            .onComplete(context.asyncAssertSuccess(response -> context.assertTrue(response.isHasRight())));
    }

    @Test
    public void userWithoutTheMessageShouldNotHaveRight(TestContext context) {
        listener.onHasRight(request(STRANGER, "/conversation/messages/" + MESSAGE))
            .onComplete(context.asyncAssertSuccess(response -> context.assertFalse(response.isHasRight())));
    }

    @Test
    public void sqlErrorShouldAnswerNoRightInsteadOfHanging(TestContext context) {
        // A message id that is not a UUID makes the cast fail in the database.
        listener.onHasRight(request(OWNER, "/conversation/messages/not-a-uuid"))
            .onComplete(context.asyncAssertSuccess(response -> context.assertFalse(response.isHasRight())));
    }

    @Test
    public void unsupportedPathShouldFail(TestContext context) {
        listener.onHasRight(request(OWNER, "folder/" + MESSAGE))
            .onComplete(context.asyncAssertFailure());
    }

    @Test
    public void invalidRequestShouldFail(TestContext context) {
        listener.onHasRight(null).onComplete(context.asyncAssertFailure());
        listener.onHasRight(new RightsOnResourceRequest(OWNER, null)).onComplete(context.asyncAssertFailure());
        listener.onHasRight(request(null, "/conversation/messages/" + MESSAGE)).onComplete(context.asyncAssertFailure());
    }

    private static ResourcesVersionsRequest versions(String... paths) {
        return new ResourcesVersionsRequest(Arrays.stream(paths).map(path -> new Resource(path, null)).collect(Collectors.toList()));
    }

    private static Map<String, String> byPath(ResourcesVersionsResponse response) {
        return response.getResources().stream().collect(Collectors.toMap(Resource::getPath, Resource::getVersion));
    }

    private static String sha256Hex(String value) throws Exception {
        final byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return String.format("%064x", new BigInteger(1, digest));
    }

    @Test
    public void versionsShouldBeTheSha256OfEachBody(TestContext context) throws Exception {
        final String expected = sha256Hex(BODY);
        final String otherExpected = sha256Hex(OTHER_BODY);
        listener.onResourcesVersions(versions("/conversation/messages/" + MESSAGE, "/conversation/messages/" + OTHER_MESSAGE))
            .onComplete(context.asyncAssertSuccess(response -> {
                final Map<String, String> versions = byPath(response);
                context.assertEquals(2, versions.size());
                context.assertEquals(expected, versions.get("/conversation/messages/" + MESSAGE));
                context.assertEquals(otherExpected, versions.get("/conversation/messages/" + OTHER_MESSAGE));
            }));
    }

    @Test
    public void unknownMessagesShouldBeLeftOut(TestContext context) {
        // A message id that is not a UUID is just unknown: ids are compared as text.
        listener.onResourcesVersions(versions("/conversation/messages/" + MESSAGE, "/conversation/messages/" + UNKNOWN_MESSAGE, "/conversation/messages/not-a-uuid"))
            .onComplete(context.asyncAssertSuccess(response ->
                context.assertEquals(Collections.singleton("/conversation/messages/" + MESSAGE), byPath(response).keySet())));
    }

    @Test
    public void versionsOfUnsupportedPathShouldFail(TestContext context) {
        listener.onResourcesVersions(versions("/onversation/message/" + MESSAGE, "/onversation/message/" + MESSAGE))
            .onComplete(context.asyncAssertFailure());
    }

    @Test
    public void invalidVersionsRequestShouldFail(TestContext context) {
        listener.onResourcesVersions(null).onComplete(context.asyncAssertFailure());
        listener.onResourcesVersions(new ResourcesVersionsRequest(null)).onComplete(context.asyncAssertFailure());
        listener.onResourcesVersions(versions()).onComplete(context.asyncAssertFailure());
    }

    private static Future<JsonArray> select(String query) {
        final Promise<JsonArray> promise = Promise.promise();
        Sql.getInstance().raw(query, result -> {
            if ("ok".equals(result.body().getString("status"))) {
                promise.complete(result.body().getJsonArray("results", new JsonArray()));
            } else {
                promise.fail(result.body().getString("message", "sql error"));
            }
        });
        return promise.future();
    }

    private static DeleteResourceRequest delete(String path) {
        return new DeleteResourceRequest(new Resource(path, null));
    }

    @Test
    public void deleteShouldRemoveTheMessageFromEveryBoxAndGiveBackTheStorage(TestContext context) {
        final Async async = context.async();
        released.clear();
        raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, total_quota) VALUES "
                + "('" + OWNER + "', '" + DELETED_MESSAGE + "', 100), ('" + STRANGER + "', '" + DELETED_MESSAGE + "', 0), "
                + "('" + STRANGER + "', '" + KEPT_MESSAGE + "', 40)")
            .compose(v -> listener.onDeleteResource(delete("/conversation/messages/" + DELETED_MESSAGE)))
            .compose(response -> {
                context.assertEquals(ModerationResponseStatus.OK, response.getStatus());
                return select("SELECT user_id::text, message_id::text FROM conversation.usermessages_v2 "
                        + "WHERE message_id IN ('" + DELETED_MESSAGE + "', '" + KEPT_MESSAGE + "')");
            })
            .onSuccess(rows -> {
                context.assertEquals(new JsonArray().add(new JsonArray().add(STRANGER).add(KEPT_MESSAGE)).encode(), rows.encode(),
                        "Only the other message must stay");
                context.assertEquals(-100L, released.get(OWNER), "The owner gets back the storage of the deleted message");
                context.assertFalse(released.containsKey(STRANGER), "Nothing to give back when the row weighed nothing");
                async.complete();
            })
            .onFailure(context::fail);
    }

    @Test
    public void deleteSqlErrorShouldAnswerErrorInsteadOfHanging(TestContext context) {
        listener.onDeleteResource(delete("/conversation/messages/not-a-uuid"))
            .onComplete(context.asyncAssertSuccess(response -> context.assertEquals(ModerationResponseStatus.ERROR, response.getStatus())));
    }

    @Test
    public void invalidOrUnsupportedDeleteShouldFail(TestContext context) {
        listener.onDeleteResource(null).onComplete(context.asyncAssertFailure());
        listener.onDeleteResource(new DeleteResourceRequest(null)).onComplete(context.asyncAssertFailure());
        listener.onDeleteResource(delete("folder/" + MESSAGE)).onComplete(context.asyncAssertFailure());
    }

    private static CopyResourceRequest copy(String path) {
        return new CopyResourceRequest(new Resource(path, null), CASE, DESTINATION);
    }

    @Test
    public void copyShouldHandOverTheMessageFormattedAsSeenByItsSender(TestContext context) throws Exception {
        final Async async = context.async();
        final String expectedVersion = sha256Hex(COPIED_BODY);
        // Display names as stored at sending time : id$displayName$groupName$groupDisplayName, blanks as spaces.
        final String displayNames = new JsonArray()
                .add(OWNER + "$Owner Name$ $ ")
                .add(STRANGER + "$Stranger Name$ $ ")
                .add(HIDDEN_RECIPIENT + "$Hidden Name$ $ ")
                .add(GROUP + "$ $Teachers group$ ").encode();
        // No usermessages row : the copy must not depend on the box of whoever reported the message.
        raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"fromName\", \"to\", cc, cci, \"displayNames\", language, state, date) VALUES "
                + "('" + COPIED_MESSAGE + "', 'Reported', '" + COPIED_BODY + "', '" + OWNER + "', 'Owner Name', "
                + "'[\"" + STRANGER + "\", \"" + GROUP + "\"]', '[]', '[\"" + HIDDEN_RECIPIENT + "\"]', '" + displayNames + "', 'fr', 'SENT', 1765445400123)")
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + COPIED_MESSAGE)))
            .compose(response -> {
                context.assertEquals("/conversation/messages/" + COPIED_MESSAGE, response.getResource().getPath());
                context.assertEquals(expectedVersion, response.getResource().getVersion());
                context.assertEquals("Reported", response.getTitle());
                context.assertEquals(COPIED_BODY, response.getBody().get("from"), "The body is the transformed stored body");
                context.assertTrue(response.getAttachments().isEmpty(), "No attachment, no embedded document");
                context.assertEquals(OWNER, response.getAuthor().getUserId());
                context.assertEquals("Owner", response.getAuthor().getFirstName());
                context.assertEquals("Name", response.getAuthor().getLastName());
                context.assertEquals(Arrays.asList(ADMINISTRATIVE_STRUCTURE, OTHER_STRUCTURE), response.getStructures(),
                        "Structures of the author, in the directory order : administrative one first");

                final JsonObject from = (JsonObject) response.getMetadata().get("from");
                context.assertEquals(OWNER, from.getString("id"));
                context.assertEquals("Owner Name", from.getString("displayName"));
                final JsonObject to = (JsonObject) response.getMetadata().get("to");
                context.assertEquals(1, to.getJsonArray("users").size());
                final JsonObject user = to.getJsonArray("users").getJsonObject(0);
                context.assertEquals(STRANGER, user.getString("id"));
                context.assertEquals("Stranger Name", user.getString("displayName"));
                context.assertEquals("Student", user.getString("profile"), "Users are completed by the directory");
                context.assertEquals(1, to.getJsonArray("groups").size());
                final JsonObject group = to.getJsonArray("groups").getJsonObject(0);
                context.assertEquals(GROUP, group.getString("id"));
                context.assertNotNull(group.getString("displayName"), "Groups get their formatted name");
                context.assertEquals(12, group.getInteger("size"), "Groups are completed by the directory");
                final JsonObject cc = (JsonObject) response.getMetadata().get("cc");
                context.assertTrue(cc.getJsonArray("users").isEmpty() && cc.getJsonArray("groups").isEmpty());
                final JsonObject cci = (JsonObject) response.getMetadata().get("cci");
                context.assertEquals(HIDDEN_RECIPIENT, cci.getJsonArray("users").getJsonObject(0).getString("id"),
                        "Read as its sender, the copy keeps the cci recipients");
                context.assertEquals("2025-12-11T09:30:00.123Z", response.getMetadata().get("sendingDate"),
                        "Sending date of the message, ISO 8601 in UTC");
                // Same version as the one listed to moderation, so that it can tell whether the message changed.
                return listener.onResourcesVersions(versions("/conversation/messages/" + COPIED_MESSAGE))
                        .map(versions -> byPath(versions).get("/conversation/messages/" + COPIED_MESSAGE));
            })
            .onSuccess(listedVersion -> {
                context.assertEquals(expectedVersion, listedVersion);
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** POST /externe without from, or a deleted sender : the message is stored with an empty from. */
    @Test
    public void copyOfSenderlessMessageShouldKeepTheExternalNameAndEveryRecipient(TestContext context) {
        final Async async = context.async();
        final String displayNames = new JsonArray().add(STRANGER + "$Stranger Name$ $ ").add(HIDDEN_RECIPIENT + "$Hidden Name$ $ ").encode();
        raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"fromName\", \"to\", cc, cci, \"displayNames\", state, date) VALUES "
                + "('" + SENDERLESS_MESSAGE + "', 'External', '" + COPIED_BODY + "', '', 'External application', "
                + "'[\"" + STRANGER + "\"]', '[]', '[\"" + HIDDEN_RECIPIENT + "\"]', '" + displayNames + "', 'SENT', 1)")
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + SENDERLESS_MESSAGE)))
            .onSuccess(response -> {
                final JsonObject from = (JsonObject) response.getMetadata().get("from");
                context.assertEquals("", from.getString("id"), "No sender account");
                context.assertEquals("External application", from.getString("displayName"));
                context.assertNull(from.getValue("displayStructure"), "No establishment without a sender account");
                context.assertNull(response.getAuthor(), "No author without a sender account");
                context.assertTrue(response.getStructures().isEmpty());
                final JsonObject to = (JsonObject) response.getMetadata().get("to");
                context.assertEquals(STRANGER, to.getJsonArray("users").getJsonObject(0).getString("id"));
                final JsonObject cci = (JsonObject) response.getMetadata().get("cci");
                context.assertEquals(HIDDEN_RECIPIENT, cci.getJsonArray("users").getJsonObject(0).getString("id"),
                        "Without sender, the copy still keeps the cci recipients");
                async.complete();
            })
            .onFailure(context::fail);
    }

    @Test
    public void copyOfUnknownMessageShouldFail(TestContext context) {
        listener.onCopyResource(copy("/conversation/messages/" + UNKNOWN_MESSAGE))
            .onComplete(context.asyncAssertFailure(th -> context.assertEquals("moderation.resource.not.found", th.getMessage())));
    }

    @Test
    public void copyShouldFailWhenTheTransformationFails(TestContext context) {
        final Async async = context.async();
        raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"to\", state, date) VALUES "
                + "('" + UNTRANSFORMABLE_MESSAGE + "', 's', '" + UNTRANSFORMABLE_BODY + "', '" + OWNER + "', '[]', 'SENT', 1) "
                + "ON CONFLICT (id) DO NOTHING")
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + UNTRANSFORMABLE_MESSAGE)))
            .onSuccess(response -> context.fail("The copy must fail without a body to hand over"))
            .onFailure(th -> {
                context.assertEquals("moderation.copy.error", th.getMessage());
                async.complete();
            });
    }

    /** Without its author's structures, no local administrator could moderate the case : better fail and retry. */
    @Test
    public void copyShouldFailWhenTheAuthorCannotBeLoaded(TestContext context) {
        final Async async = context.async();
        raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"to\", state, date) VALUES "
                + "('" + UNREACHABLE_AUTHOR_MESSAGE + "', 's', '" + COPIED_BODY + "', '" + UNREACHABLE_AUTHOR + "', '[]', 'SENT', 1) "
                + "ON CONFLICT (id) DO NOTHING")
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + UNREACHABLE_AUTHOR_MESSAGE)))
            .onSuccess(response -> context.fail("The copy must fail without its author"))
            .onFailure(th -> {
                context.assertEquals("moderation.copy.error", th.getMessage());
                async.complete();
            });
    }

    private static Future<Void> messageWithAttachment(String messageId, String body, String attachmentId) {
        return raw("INSERT INTO conversation.messages (id, subject, body, \"from\", \"to\", state, date) VALUES "
                + "('" + messageId + "', 's', '" + body + "', '" + OWNER + "', '[]', 'SENT', 1) ON CONFLICT (id) DO NOTHING")
            .compose(v -> raw("INSERT INTO conversation.attachments (id, name, charset, filename, \"contentType\", \"contentTransferEncoding\", size) "
                + "VALUES ('" + attachmentId + "', 'file', 'UTF-8', 'report.pdf', 'application/pdf', '7bit', 10) ON CONFLICT (id) DO NOTHING"))
            // Attached in the boxes of two users : handed over once.
            .compose(v -> raw("INSERT INTO conversation.usermessagesattachments (user_id, message_id, attachment_id) VALUES "
                + "('" + OWNER + "', '" + messageId + "', '" + attachmentId + "'), ('" + STRANGER + "', '" + messageId + "', '" + attachmentId + "') "
                + "ON CONFLICT DO NOTHING"));
    }

    @Test
    public void copyShouldHandOverTheAttachmentsAndTheEmbeddedDocumentsCopiedUnderTheDestination(TestContext context) {
        final Async async = context.async();
        messageWithAttachment(FILES_MESSAGE, FILES_BODY, ATTACHMENT)
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + FILES_MESSAGE)))
            .onSuccess(response -> {
                final List<Attachment> attachments = response.getAttachments();
                context.assertEquals(2, attachments.size(), "The missing document is left out");
                context.assertEquals(ATTACHMENT, attachments.get(0).getId());
                context.assertEquals("application/pdf", attachments.get(0).getContentType());
                context.assertFalse(attachments.get(0).isEmbedded());
                context.assertEquals("report.pdf", attachments.get(0).getFilename());
                context.assertEquals(DOCUMENT_FILE, attachments.get(1).getId(), "An embedded document is handed over by its file");
                context.assertEquals("image/png", attachments.get(1).getContentType());
                context.assertTrue(attachments.get(1).isEmbedded());
                context.assertEquals("drawing.png", attachments.get(1).getFilename(), "Named as in the workspace");

                context.assertEquals(DESTINATION + "/" + ATTACHMENT, copies.get(ATTACHMENT), "Copied under the destination given by moderation");
                context.assertEquals(DESTINATION + "/" + DOCUMENT_FILE, copies.get(DOCUMENT_FILE));

                final JsonArray content = new JsonObject(response.getBody()).getJsonArray("content");
                context.assertEquals("/moderation/api/v1/attachments/" + CASE + "/" + DOCUMENT_FILE,
                        content.getJsonObject(0).getJsonObject("attrs").getString("src"), "The same file can be in several cases");
                context.assertEquals("/workspace/document/" + MISSING_DOCUMENT,
                        content.getJsonObject(1).getJsonObject("attrs").getString("src"), "A missing document keeps its URL");
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** A partial copy would be taken for the whole message : better fail, moderation retries under the same keys. */
    @Test
    public void copyShouldFailWhenAFileCannotBeCopied(TestContext context) {
        final Async async = context.async();
        messageWithAttachment(UNCOPYABLE_MESSAGE, COPIED_BODY, UNCOPYABLE_ATTACHMENT)
            .compose(v -> listener.onCopyResource(copy("/conversation/messages/" + UNCOPYABLE_MESSAGE)))
            .onSuccess(response -> context.fail("The copy must fail without all its files"))
            .onFailure(th -> {
                context.assertEquals("moderation.copy.error", th.getMessage());
                async.complete();
            });
    }

    @Test
    public void invalidOrUnsupportedCopyShouldFail(TestContext context) {
        listener.onCopyResource(null).onComplete(context.asyncAssertFailure());
        listener.onCopyResource(new CopyResourceRequest(null, CASE, DESTINATION)).onComplete(context.asyncAssertFailure());
        listener.onCopyResource(copy("folder/" + MESSAGE)).onComplete(context.asyncAssertFailure());
    }

    /** Without a destination, the files would be copied at the root of the bucket. */
    @Test
    public void copyWithoutDestinationShouldFail(TestContext context) {
        for (String destination : new String[] {null, "", " "}) {
            listener.onCopyResource(new CopyResourceRequest(new Resource("/conversation/messages/" + MESSAGE, null), CASE, destination))
                    .onComplete(context.asyncAssertFailure(th -> context.assertEquals("moderation.invalid.request", th.getMessage())));
        }
    }

    /** Without a case, the body could not point to the copied files. */
    @Test
    public void copyWithoutCaseShouldFail(TestContext context) {
        for (String caseId : new String[] {null, "", " "}) {
            listener.onCopyResource(new CopyResourceRequest(new Resource("/conversation/messages/" + MESSAGE, null), caseId, DESTINATION))
                    .onComplete(context.asyncAssertFailure(th -> context.assertEquals("moderation.invalid.request", th.getMessage())));
        }
    }
}
