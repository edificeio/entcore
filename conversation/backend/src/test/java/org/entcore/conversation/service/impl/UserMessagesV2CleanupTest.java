package org.entcore.conversation.service.impl;

import fr.wseduc.transformer.IContentTransformerClient;
import io.vertx.core.AbstractVerticle;
import io.vertx.core.Context;
import io.vertx.core.DeploymentOptions;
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
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.Arrays;
import java.util.Collections;

/**
 * Deleting links must work on usermessages_v2, and the orphan cleanup and purge must read that table :
 * the legacy usermessages table is no longer written, so every message would look orphan through it.
 */
@RunWith(VertxUnitRunner.class)
public class UserMessagesV2CleanupTest {
    private static final TestHelper test = TestHelper.helper();
    private static final String SCHEMA = "conversation";
    private static final String USER = "dddddddd-0000-0000-0000-000000000001";
    private static final String KEPT = "eeeeeeee-0000-0000-0000-000000000001";
    private static final String TRASHED = "eeeeeeee-0000-0000-0000-000000000002";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static ConversationService conversationService;
    private static DeleteOrphan deleteOrphan;
    private static Context deleteOrphanContext;

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        Config.getInstance().setConfig(new JsonObject());
        conversationService = new SqlConversationService(test.vertx(), SCHEMA, IContentTransformerClient.noop,
                IContentTransformerEventRecorder.noop);
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
        // DeleteOrphan reads its settings from the configuration of the verticle it is created in.
        test.vertx().deployVerticle(new AbstractVerticle() {
            @Override
            public void start() {
                deleteOrphan = new DeleteOrphan(null);
                deleteOrphanContext = vertx.getOrCreateContext();
            }
        }, new DeploymentOptions().setConfig(new JsonObject()), context.asyncAssertSuccess());
    }

    @Before
    public void resetFixtures(TestContext context) {
        raw("DELETE FROM conversation.messages")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + KEPT + "', 'b', 'u', '[]', 'SENT', 1), ('" + TRASHED + "', 'b', 'u', '[]', 'SENT', 1)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, trashed) VALUES "
                + "('" + USER + "', '" + KEPT + "', false), ('" + USER + "', '" + TRASHED + "', true)"))
            .onComplete(context.asyncAssertSuccess());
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

    private static Future<Void> deleteFromTrash(String messageId) {
        final UserInfos user = new UserInfos();
        user.setUserId(USER);
        final Promise<Void> promise = Promise.promise();
        conversationService.delete(Collections.singletonList(messageId), false, user, result -> {
            if (result.isRight()) {
                promise.complete();
            } else {
                promise.fail(result.left().getValue());
            }
        });
        return promise.future();
    }

    private static Future<Void> runDeleteOrphan() {
        final Promise<Void> promise = Promise.promise();
        deleteOrphanContext.runOnContext(v -> deleteOrphan.deleteOrphanEntitiesInBatches().onComplete(promise));
        return promise.future();
    }

    @Test
    public void deleteOrphan_shouldRemoveOnlyTheMessageWithoutLink(TestContext context) {
        deleteFromTrash(TRASHED)
            .compose(v -> runDeleteOrphan())
            .compose(v -> raw("SELECT id FROM conversation.messages"))
            .onComplete(context.asyncAssertSuccess(messages ->
                context.assertEquals(new JsonArray().add(new JsonArray().add(KEPT)), messages)));
    }

    @Test
    public void purgeMessages_shouldRemoveTheLinks(TestContext context) {
        conversationService.purgeMessages(Arrays.asList(KEPT, TRASHED))
            .compose(v -> raw("SELECT count(*) FROM conversation.usermessages_v2"))
            .onComplete(context.asyncAssertSuccess(count ->
                context.assertEquals(0, count.getJsonArray(0).getInteger(0))));
    }

    @Test
    public void getMessagesToPurge_shouldReadTheNewLinks(TestContext context) {
        raw("UPDATE conversation.messages SET date = (EXTRACT(EPOCH FROM NOW()) * 1000)::bigint WHERE id = '" + KEPT + "'")
            .compose(v -> conversationService.getMessagesToPurge())
            .onComplete(context.asyncAssertSuccess(messages ->
                context.assertEquals("[{\"message_id\":\"" + KEPT + "\"}]", messages.encode())));
    }
}
