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

import fr.wseduc.transformer.IContentTransformerClient;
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

import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

/**
 * Permanent deletion of a folder (IMPULS-6839): its message links are removed by the foreign key, which looks them up
 * by folder_id alone.
 */
@RunWith(VertxUnitRunner.class)
public class DeleteFolderTest {

    private static final TestHelper test = TestHelper.helper();
    static final String SCHEMA = "conversation";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static final String OWNER = "aaaaaaaa-0000-0000-0000-000000000001";
    private static final String OTHER = "aaaaaaaa-0000-0000-0000-000000000002";
    private static final String MESSAGE_1 = "bbbbbbbb-0000-0000-0000-000000000001";
    private static final String MESSAGE_2 = "bbbbbbbb-0000-0000-0000-000000000002";
    private static final String MESSAGE_3 = "bbbbbbbb-0000-0000-0000-000000000003";

    static ConversationService conversationService;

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

    private Future<Void> deleteFolder(String folderId, String userId) {
        final Promise<Void> promise = Promise.promise();
        final UserInfos user = new UserInfos();
        user.setUserId(userId);
        conversationService.deleteFolder(folderId, false, user, res -> {
            if (res.isRight()) {
                promise.complete();
            } else {
                promise.fail(res.left().getValue());
            }
        });
        return promise.future();
    }

    @Test
    public void deleteFolderShouldRemoveOnlyItsOwnLinks(TestContext context) {
        final Async async = context.async();
        raw("INSERT INTO conversation.folders (id, user_id, name, trashed) VALUES "
                + "('deleted', '" + OWNER + "', 'deleted', true), "
                + "('kept', '" + OWNER + "', 'kept', true), "
                + "('other', '" + OTHER + "', 'other', true)")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES "
                + "('" + MESSAGE_1 + "', 'b', 'sender', '[]', 'SENT', 1), "
                + "('" + MESSAGE_2 + "', 'b', 'sender', '[]', 'SENT', 2), "
                + "('" + MESSAGE_3 + "', 'b', 'sender', '[]', 'SENT', 3)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, folder_id, is_recipient, msg_state, msg_date) VALUES "
                + "('" + OWNER + "', '" + MESSAGE_1 + "', 'deleted', true, 'SENT', 1), "
                + "('" + OWNER + "', '" + MESSAGE_2 + "', 'kept', true, 'SENT', 2), "
                + "('" + OWNER + "', '" + MESSAGE_3 + "', NULL, true, 'SENT', 3), "
                + "('" + OTHER + "', '" + MESSAGE_1 + "', 'other', true, 'SENT', 1)"))
            .compose(v -> deleteFolder("deleted", OWNER))
            .compose(v -> raw("SELECT string_agg(coalesce(folder_id, 'none'), ',' ORDER BY folder_id) FROM conversation.usermessages_v2"))
            .onSuccess(links -> {
                context.assertEquals("kept,other,none", links.getJsonArray(0).getString(0));
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** Without an index starting with folder_id, each deleted folder reads a whole index or table. */
    @Test
    public void linksShouldBeIndexedByFolder(TestContext context) {
        final Async async = context.async();
        raw("SELECT count(*) FROM pg_index i "
                + "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = i.indkey[0] "
                + "WHERE i.indrelid = 'conversation.usermessages_v2'::regclass AND i.indisvalid AND a.attname = 'folder_id'")
            .onSuccess(indexes -> {
                context.assertEquals(1, indexes.getJsonArray(0).getInteger(0));
                async.complete();
            })
            .onFailure(context::fail);
    }
}
