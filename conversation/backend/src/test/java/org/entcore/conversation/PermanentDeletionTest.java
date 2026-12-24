/*
 * Copyright © "Open Digital Education", 2026
 *
 * This program is published by "Open Digital Education".
 * You must indicate the name of the software and the company in any production /contribution
 * using the software and indicate on the home page of the software industry in question,
 * "powered by Open Digital Education" with a reference to the website: https://opendigitaleducation.com/.
 *
 * This program is free software, licensed under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, version 3 of the License.
 *
 * You can redistribute this application and/or modify it since you respect the terms of the GNU Affero General Public License.
 * If you modify the source code and then use this modified source code in your creation, you must make available the source code of your modifications.
 *
 * You should have received a copy of the GNU Affero General Public License along with the software.
 * If not, please see : <http://www.gnu.org/licenses/>. Full compliance requires reading the terms of this license and following its directives.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */
package org.entcore.conversation;

import java.util.Collections;

import fr.wseduc.transformer.IContentTransformerClient;
import fr.wseduc.webutils.Either;
import org.entcore.common.editor.IContentTransformerEventRecorder;
import org.entcore.common.sql.Sql;
import org.entcore.common.user.UserInfos;
import org.entcore.common.utils.Config;
import org.entcore.conversation.service.ConversationService;
import org.entcore.conversation.service.impl.SqlConversationService;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

/**
 * Permanent deletion of messages and folders from the trash. The quota of the user is given back from its result :
 * the wait must follow the configured timeout, not the 30 seconds of the bus (IMPULS-6054).
 */
@RunWith(VertxUnitRunner.class)
public class PermanentDeletionTest {

    private static final TestHelper test = TestHelper.helper();
    static final String SCHEMA = "conversation";
    /** Duration of the deletion of one message, in seconds. */
    private static final int DELETION_DURATION = 1;

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static final String USER = "00000000-0000-0000-0007-000000000001";
    private static final String MESSAGE = "00000000-0000-0000-0008-000000000001";
    private static final String FOLDER = "00000000-0000-0000-0009-000000000001";

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        Config.getInstance().setConfig(new JsonObject());
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
    }

    /** One message in a folder, both in the trash. Its deletion is slow. */
    @Before
    public void insertTrash(TestContext context) {
        raw("TRUNCATE conversation.messages, conversation.usermessages_v2, conversation.folders CASCADE")
            .compose(v -> raw("CREATE OR REPLACE FUNCTION conversation.slowDelete() RETURNS TRIGGER AS $$ BEGIN "
                + "PERFORM pg_sleep(" + DELETION_DURATION + "); RETURN OLD; END $$ LANGUAGE plpgsql"))
            .compose(v -> raw("DROP TRIGGER IF EXISTS slowDelete_trigger ON conversation.usermessages_v2"))
            .compose(v -> raw("CREATE TRIGGER slowDelete_trigger BEFORE DELETE ON conversation.usermessages_v2 "
                + "FOR EACH ROW EXECUTE PROCEDURE conversation.slowDelete()"))
            .compose(v -> raw("INSERT INTO conversation.folders (id, user_id, name, trashed) VALUES "
                + "('" + FOLDER + "', '" + USER + "', 'f', true)"))
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + MESSAGE + "', 'b', 'u', '[]', 'SENT', 1)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, folder_id, trashed, total_quota) VALUES "
                + "('" + USER + "', '" + MESSAGE + "', '" + FOLDER + "', true, 100)"))
            .onComplete(context.asyncAssertSuccess());
    }

    private Future<JsonArray> raw(String query) {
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

    private static SqlConversationService service() {
        return new SqlConversationService(test.vertx(), SCHEMA, IContentTransformerClient.noop,
                IContentTransformerEventRecorder.noop);
    }

    private static UserInfos user() {
        final UserInfos user = new UserInfos();
        user.setUserId(USER);
        return user;
    }

    /** @return the quota to give back */
    private static Future<Long> quota(Either<String, JsonArray> result) {
        return result.isRight()
            ? Future.succeededFuture(result.right().getValue().getJsonArray(0).getJsonObject(0).getLong("totalquota"))
            : Future.failedFuture(result.left().getValue());
    }

    private static Future<Long> deleteMessage(ConversationService service) {
        final Promise<Long> promise = Promise.promise();
        service.delete(Collections.singletonList(MESSAGE), false, user(), result -> quota(result).onComplete(promise));
        return promise.future();
    }

    private static Future<Long> deleteFolder(ConversationService service) {
        final Promise<Long> promise = Promise.promise();
        service.deleteFolder(FOLDER, false, user(), result -> quota(result).onComplete(promise));
        return promise.future();
    }

    /** The deletion goes on in the database after the timeout : wait for its end, or it would block the next test. */
    private static void checkTimeout(TestContext context, Future<Long> deletion) {
        final Async async = context.async();
        deletion.onComplete(result -> test.vertx().setTimer(DELETION_DURATION * 1000L + 500, t -> {
            context.assertTrue(result.failed(), "The deletion must be awaited for the configured timeout only");
            async.complete();
        }));
    }

    @Test
    public void deletedMessagesShouldGiveTheirQuotaBack(TestContext context) {
        deleteMessage(service()).onComplete(context.asyncAssertSuccess(quota -> context.assertEquals(100L, quota)));
    }

    @Test
    public void deletedFolderShouldGiveTheQuotaOfItsMessagesBack(TestContext context) {
        deleteFolder(service()).onComplete(context.asyncAssertSuccess(quota -> context.assertEquals(100L, quota)));
    }

    @Test
    public void deletedMessagesShouldBeAwaitedForTheConfiguredTimeout(TestContext context) {
        checkTimeout(context, deleteMessage(service().setSendTimeout(300)));
    }

    @Test
    public void deletedFolderShouldBeAwaitedForTheConfiguredTimeout(TestContext context) {
        checkTimeout(context, deleteFolder(service().setSendTimeout(300)));
    }
}
