package org.entcore.conversation;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.sql.Sql;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * A message must be flagged orphan when its last usermessages_v2 link goes, whether the schema is created from
 * scratch or upgraded from 7.1.x, where 029 is already played but the orphan flag (031) is not.
 */
@RunWith(VertxUnitRunner.class)
public class OrphanMessageTriggerTest {
    private static final TestHelper test = TestHelper.helper();
    private static final String SCHEMA = "conversation";
    private static final String MESSAGE = "eeeeeeee-0000-0000-0000-000000000001";
    private static final String USER_1 = "dddddddd-0000-0000-0000-000000000001";
    private static final String USER_2 = "dddddddd-0000-0000-0000-000000000002";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
    }

    @Before
    public void resetFixtures(TestContext context) {
        raw("DELETE FROM conversation.messages")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + MESSAGE + "', 'b', 'u', '[]', 'SENT', 1)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id) VALUES "
                + "('" + USER_1 + "', '" + MESSAGE + "'), ('" + USER_2 + "', '" + MESSAGE + "')"))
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

    /** Plays a migration the way DB.loadScripts does : comments stripped, on a single line. */
    private static Future<JsonArray> play(String filename) {
        return test.vertx().fileSystem().readFile("sql/" + filename)
            .compose(script -> raw(script.toString()
                .replaceAll("\\-\\-\\s.*(\r|\n|$)", "").replaceAll("(\r|\n|\t)", " ")));
    }

    /** Orphan flag after the first link is deleted, then after the last one. */
    private static Future<String> flagsWhileDeletingLinks() {
        final String select = "SELECT orphan FROM conversation.messages WHERE id = '" + MESSAGE + "'";
        return raw("DELETE FROM conversation.usermessages_v2 WHERE user_id = '" + USER_1 + "'")
            .compose(v -> raw(select))
            .compose(first -> raw("DELETE FROM conversation.usermessages_v2 WHERE user_id = '" + USER_2 + "'")
                .compose(v -> raw(select))
                .map(last -> first.getJsonArray(0).getBoolean(0) + "," + last.getJsonArray(0).getBoolean(0)));
    }

    @Test
    public void freshInstall_shouldFlagOnlyWhenTheLastLinkGoes(TestContext context) {
        flagsWhileDeletingLinks()
            .onComplete(context.asyncAssertSuccess(flags -> context.assertEquals("false,true", flags)));
    }

    @Test
    public void upgradeFrom71x_shouldFlagOnlyWhenTheLastLinkGoes(TestContext context) {
        // Back to the 7.1.x schema : usermessages_v2 is there, nothing about the orphan flag is.
        // The legacy table may have been dropped too, at the end of the manual migration.
        raw("DROP TABLE conversation.usermessages; "
                + "DROP FUNCTION conversation.flagOrphanMessage() CASCADE; "
                + "DROP FUNCTION conversation.flagOrphanAttachment() CASCADE; "
                + "DROP FUNCTION conversation.flagOrphanThread() CASCADE; "
                + "ALTER TABLE conversation.messages DROP COLUMN orphan; "
                + "ALTER TABLE conversation.attachments DROP COLUMN orphan; "
                + "ALTER TABLE conversation.threads DROP COLUMN orphan;")
            .compose(v -> play("031-conversation-orphan-flag.sql"))
            .compose(v -> flagsWhileDeletingLinks())
            .onComplete(context.asyncAssertSuccess(flags -> context.assertEquals("false,true", flags)));
    }

    @Test
    public void replay_shouldKeepTheFlagsAndTheTrigger(TestContext context) {
        // Environments that played it under its former name, 024-conversation-orphan-flag, play it again.
        raw("UPDATE conversation.messages SET orphan = true WHERE id = '" + MESSAGE + "'")
            .compose(v -> play("031-conversation-orphan-flag.sql"))
            .compose(v -> raw("SELECT orphan FROM conversation.messages WHERE id = '" + MESSAGE + "'"))
            .compose(rows -> {
                context.assertTrue(rows.getJsonArray(0).getBoolean(0));
                return raw("UPDATE conversation.messages SET orphan = false WHERE id = '" + MESSAGE + "'");
            })
            .compose(v -> flagsWhileDeletingLinks())
            .onComplete(context.asyncAssertSuccess(flags -> context.assertEquals("false,true", flags)));
    }
}
