package org.entcore.conversation;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.sql.Sql;
import org.entcore.test.TestHelper;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Databases created before PostgreSQL 12 keep, under another name, the foreign key from usermessagesattachments to
 * the legacy usermessages table : it must be dropped, or no attachment can be linked to a new message.
 */
@RunWith(VertxUnitRunner.class)
public class LegacyAttachmentsFkTest {
    private static final TestHelper test = TestHelper.helper();
    private static final String SCHEMA = "conversation";
    private static final String USER = "dddddddd-0000-0000-0000-000000000001";
    private static final String MESSAGE = "eeeeeeee-0000-0000-0000-000000000001";
    private static final String LINK_ATTACHMENT = "INSERT INTO conversation.usermessagesattachments "
            + "(user_id, message_id, attachment_id) VALUES ('" + USER + "', '" + MESSAGE + "', 'a1')";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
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

    /** Plays a migration the way DB.loadScripts does : comments stripped, on a single line. */
    private static Future<JsonArray> play(String filename) {
        return test.vertx().fileSystem().readFile("sql/" + filename)
            .compose(script -> raw(script.toString()
                .replaceAll("\\-\\-\\s.*(\r|\n|$)", "").replaceAll("(\r|\n|\t)", " ")));
    }

    @Test
    public void attachment_shouldBeLinkedOnceTheLegacyForeignKeyIsDropped(TestContext context) {
        raw("ALTER TABLE conversation.usermessagesattachments ADD CONSTRAINT usermessagesattachments_user_id_fkey "
                + "FOREIGN KEY (user_id, message_id) REFERENCES conversation.usermessages ON DELETE CASCADE")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + MESSAGE + "', 'b', 'u', '[]', 'SENT', 1)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id) VALUES "
                + "('" + USER + "', '" + MESSAGE + "')"))
            .compose(v -> raw("INSERT INTO conversation.attachments (id, name, charset, filename, \"contentType\", "
                + "\"contentTransferEncoding\", size) VALUES ('a1', 'n', 'c', 'f', 't', 'e', 1)"))
            .compose(v -> raw(LINK_ATTACHMENT).transform(link -> {
                context.assertTrue(link.failed(), "The legacy foreign key must reject the link");
                return play("032-conversation-drop-legacy-attachments-fk.sql");
            }))
            .compose(v -> raw(LINK_ATTACHMENT))
            .onComplete(context.asyncAssertSuccess());
    }
}
