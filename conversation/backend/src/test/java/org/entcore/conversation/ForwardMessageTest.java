package org.entcore.conversation;

import fr.wseduc.transformer.IContentTransformerClient;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.editor.IContentTransformerEventRecorder;
import org.entcore.common.sql.Sql;
import org.entcore.common.user.UserInfos;
import org.entcore.common.utils.Config;
import org.entcore.conversation.service.ConversationService;
import org.entcore.conversation.service.impl.SqlConversationService;
import org.entcore.test.TestHelper;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.EnumSet;
import java.util.UUID;

/**
 * `response` and `forwarded` flags of the folder listing, and the forward that feeds them.
 * Each test works on its own original message, received by USER and OTHER.
 */
@RunWith(VertxUnitRunner.class)
public class ForwardMessageTest {
    private static final TestHelper test = TestHelper.helper();
    private static final String SCHEMA = "conversation";
    private static final String USER = "aaaaaaaa-0000-0000-0000-000000000001";
    private static final String OTHER = "aaaaaaaa-0000-0000-0000-000000000002";
    private static final String AUTHOR = "aaaaaaaa-0000-0000-0000-000000000003";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static ConversationService conversationService;

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        Config.getInstance().setConfig(new JsonObject());
        conversationService = new SqlConversationService(test.vertx(), SCHEMA, IContentTransformerClient.noop,
                IContentTransformerEventRecorder.noop);
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
    }

    private static Future<JsonArray> raw(String query) {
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

    private static Future<String> original() {
        final String id = UUID.randomUUID().toString();
        return raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + id + "', 'b', '" + AUTHOR + "', '[\"" + USER + "\",\"" + OTHER + "\"]', 'SENT', 1000)")
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 "
                + "(user_id, message_id, is_recipient, is_sender, msg_state, msg_date) VALUES "
                + "('" + USER + "', '" + id + "', true, false, 'SENT', 1000),"
                + "('" + OTHER + "', '" + id + "', true, false, 'SENT', 1000)"))
            .map(id);
    }

    /** Draft of a user, linked to a parent when it is not null. */
    private static Future<String> draft(String author, String parentId) {
        final String id = UUID.randomUUID().toString();
        return raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date, parent_id) VALUES "
                + "('" + id + "', 'b', '" + author + "', '[]', 'DRAFT', 2000, "
                + (parentId == null ? "NULL" : "'" + parentId + "'") + ")")
            .map(id);
    }

    /** Draft of USER created through the service, as POST draft does. */
    private static Future<String> savedDraft(String parentId, boolean forward) {
        final Promise<String> promise = Promise.promise();
        final JsonObject message = new JsonObject().put("subject", "s").put("to", new JsonArray());
        conversationService.saveDraft(parentId, null, forward, message, user(USER), res -> {
            if (res.isRight()) {
                promise.complete(message.getString("id"));
            } else {
                promise.fail(res.left().getValue());
            }
        }, null);
        return promise.future();
    }

    private static Future<Void> send(String id) {
        return raw("UPDATE conversation.messages SET state = 'SENT' WHERE id = '" + id + "'").mapEmpty();
    }

    private static UserInfos user(String id) {
        final UserInfos user = new UserInfos();
        user.setUserId(id);
        return user;
    }

    private static Future<Void> forward(String originalId, String draftId, String userId) {
        final Promise<Void> promise = Promise.promise();
        conversationService.forwardAttachments(originalId, draftId, user(userId), res -> {
            if (res.isRight()) {
                promise.complete();
            } else {
                promise.fail(res.left().getValue());
            }
        });
        return promise.future();
    }

    private static Future<Void> assertFlags(TestContext context, String userId, String id, boolean response, boolean forwarded) {
        final Promise<Void> promise = Promise.promise();
        conversationService.list("INBOX", null, user(userId), 0, 25, null,
                EnumSet.of(ConversationService.State.SENT, ConversationService.State.RECALL), res -> {
            context.assertTrue(res.isRight());
            final JsonObject message = res.right().getValue().stream().map(JsonObject.class::cast)
                    .filter(m -> id.equals(m.getString("id"))).findFirst().orElse(null);
            context.assertNotNull(message);
            context.assertEquals(response, message.getBoolean("response"));
            context.assertEquals(forwarded, message.getBoolean("forwarded"));
            promise.complete();
        });
        return promise.future();
    }

    @Test
    public void reply_shouldOnlySetResponse(TestContext context) {
        original().compose(id -> draft(USER, id).compose(ForwardMessageTest::send)
                .compose(v -> assertFlags(context, USER, id, true, false)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldOnlySetForwardedOnceSentAndOnlyForItsAuthor(TestContext context) {
        original().compose(id -> draft(USER, id)
                .compose(draftId -> forward(id, draftId, USER)
                    .compose(v -> assertFlags(context, USER, id, false, false))
                    .compose(v -> send(draftId)))
                .compose(v -> assertFlags(context, USER, id, false, true))
                .compose(v -> assertFlags(context, OTHER, id, false, false)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void saveDraft_shouldFlagAForwardWithoutTheAttachmentsCall(TestContext context) {
        original().compose(id -> savedDraft(id, true).compose(ForwardMessageTest::send)
                .compose(v -> assertFlags(context, USER, id, false, true)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void saveDraft_shouldNotFlagAReply(TestContext context) {
        original().compose(id -> savedDraft(id, false).compose(ForwardMessageTest::send)
                .compose(v -> assertFlags(context, USER, id, true, false)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldBeFoundWhenTheDraftHadNoParent(TestContext context) {
        original().compose(id -> draft(USER, null)
                .compose(draftId -> forward(id, draftId, USER).compose(v -> send(draftId)))
                .compose(v -> assertFlags(context, USER, id, false, true)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldRejectAMessageForwardingItself(TestContext context) {
        draft(USER, null).compose(draftId -> forward(draftId, draftId, USER))
            .onComplete(context.asyncAssertFailure(e ->
                context.assertEquals("conversation.error.forward.itself", e.getMessage())));
    }

    @Test
    public void forward_shouldKeepTheExistingParent(TestContext context) {
        original().compose(parentId -> original().compose(otherId -> draft(USER, parentId)
                .compose(draftId -> forward(otherId, draftId, USER)
                    .compose(v -> raw("SELECT parent_id FROM conversation.messages WHERE id = '" + draftId + "'")))
                .map(rows -> {
                    context.assertEquals(parentId, rows.getJsonArray(0).getString(0));
                    return null;
                })))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldNotRewriteADraftAlreadyFlagged(TestContext context) {
        // ctid is the physical location of the row, which changes on every update.
        original().compose(id -> savedDraft(id, true)
                .compose(draftId -> rowLocation(draftId)
                    .compose(before -> forward(id, draftId, USER)
                        .compose(v -> rowLocation(draftId))
                        .map(after -> {
                            context.assertEquals(before, after);
                            return null;
                        }))))
            .onComplete(context.asyncAssertSuccess());
    }

    private static Future<String> rowLocation(String id) {
        return raw("SELECT ctid::text FROM conversation.messages WHERE id = '" + id + "'")
            .map(rows -> rows.getJsonArray(0).getString(0));
    }

    @Test
    public void replyAndForward_shouldSetBothFlags(TestContext context) {
        original().compose(id -> draft(USER, id).compose(ForwardMessageTest::send)
                .compose(v -> draft(USER, id))
                .compose(draftId -> forward(id, draftId, USER).compose(v -> send(draftId)))
                .compose(v -> assertFlags(context, USER, id, true, true)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldNotFlagASentMessageNorTheDraftOfSomeoneElse(TestContext context) {
        original().compose(id -> draft(USER, id)
                .compose(sentId -> send(sentId).compose(v -> forward(id, sentId, USER)))
                .compose(v -> assertFlags(context, USER, id, true, false))
                .compose(v -> draft(OTHER, id))
                .compose(draftId -> forward(id, draftId, USER).compose(v -> send(draftId)))
                .compose(v -> assertFlags(context, OTHER, id, true, false)))
            .onComplete(context.asyncAssertSuccess());
    }

    @Test
    public void forward_shouldLinkTheAttachmentsToTheDraft(TestContext context) {
        final String attachment = UUID.randomUUID().toString();
        original().compose(id -> raw("INSERT INTO conversation.attachments (id, name, charset, filename, \"contentType\", "
                    + "\"contentTransferEncoding\", size) VALUES ('" + attachment + "', 'a', 'utf-8', 'a.txt', 'text/plain', '7bit', 1)")
                .compose(v -> raw("INSERT INTO conversation.usermessagesattachments (user_id, message_id, attachment_id) "
                    + "VALUES ('" + USER + "', '" + id + "', '" + attachment + "')"))
                .compose(v -> draft(USER, id))
                .compose(draftId -> forward(id, draftId, USER)
                    .compose(v -> raw("SELECT attachment_id FROM conversation.usermessagesattachments WHERE message_id = '" + draftId + "'"))))
            .onComplete(context.asyncAssertSuccess(rows ->
                context.assertEquals(attachment, rows.getJsonArray(0).getString(0))));
    }
}
