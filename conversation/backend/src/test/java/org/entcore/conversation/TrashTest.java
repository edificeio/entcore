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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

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
 * Moving messages to the trash (IMPULS-6378): a thread leaves the list of the user with its last visible message.
 */
@RunWith(VertxUnitRunner.class)
public class TrashTest {

    private static final TestHelper test = TestHelper.helper();
    static final String SCHEMA = "conversation";

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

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

    private Future<Void> trash(String userId, String... messageIds) {
        final Promise<Void> promise = Promise.promise();
        final UserInfos user = new UserInfos();
        user.setUserId(id(userId));
        conversationService.trash(Arrays.stream(messageIds).map(TrashTest::id).collect(Collectors.toCollection(ArrayList::new)), user, res -> {
            if (res.isRight()) {
                promise.complete();
            } else {
                promise.fail(res.left().getValue());
            }
        });
        return promise.future();
    }

    /** User and message ids are UUIDs since usermessages_v2: readable names are mapped to stable UUIDs. */
    private static String id(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes()).toString();
    }

    private Future<JsonArray> thread(String threadId, String... messageIds) {
        final String messages = Arrays.stream(messageIds)
            .map(m -> "('" + id(m) + "', 'b', 'sender', '[]', 'SENT', 1000, 's', '" + threadId + "')")
            .collect(Collectors.joining(","));
        return raw("INSERT INTO conversation.threads (id, date, subject, \"from\", \"to\") VALUES ('" + threadId + "', 1000, 's', 'sender', '[]')")
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date, subject, thread_id) VALUES " + messages));
    }

    /** Links a user to a thread and to some of its messages, all visible. */
    private Future<JsonArray> link(String userId, String threadId, String... messageIds) {
        final String links = Arrays.stream(messageIds)
            .map(m -> "('" + id(userId) + "', '" + id(m) + "', true, 'SENT', 1000)")
            .collect(Collectors.joining(","));
        return raw("INSERT INTO conversation.userthreads (user_id, thread_id) VALUES ('" + id(userId) + "', '" + threadId + "')")
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, is_recipient, msg_state, msg_date) VALUES " + links));
    }

    private Future<String> threadsOf(String userId) {
        return raw("SELECT coalesce(string_agg(thread_id, ',' ORDER BY thread_id), '') FROM conversation.userthreads WHERE user_id = '" + id(userId) + "'")
            .map(rows -> rows.getJsonArray(0).getString(0));
    }

    @Test
    public void trashShouldUnlinkThreadWithItsLastVisibleMessage(TestContext context) {
        final Async async = context.async();
        thread("last-t", "last-m1", "last-m2")
            .compose(v -> link("last-u", "last-t", "last-m1", "last-m2"))
            .compose(v -> trash("last-u", "last-m1"))
            .compose(v -> threadsOf("last-u"))
            .compose(threads -> {
                context.assertEquals("last-t", threads, "The thread still has a visible message");
                return trash("last-u", "last-m2");
            })
            .compose(v -> threadsOf("last-u"))
            .compose(threads -> {
                context.assertEquals("", threads, "The thread has no visible message left");
                return raw("SELECT count(*) FROM conversation.usermessages_v2 WHERE user_id = '" + id("last-u") + "' AND trashed");
            })
            .onSuccess(trashed -> {
                context.assertEquals(2, trashed.getJsonArray(0).getInteger(0), "Both messages must be in the trash");
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** Messages of several threads in one selection: each thread is decided on its own. */
    @Test
    public void trashShouldHandleSelectionAcrossThreads(TestContext context) {
        final Async async = context.async();
        thread("sel1-t", "sel1-m1")
            .compose(v -> thread("sel2-t", "sel2-m1", "sel2-m2"))
            .compose(v -> thread("sel3-t", "sel3-m1"))
            .compose(v -> link("sel-u", "sel1-t", "sel1-m1"))
            .compose(v -> link("sel-u", "sel2-t", "sel2-m1", "sel2-m2"))
            .compose(v -> link("sel-u", "sel3-t", "sel3-m1"))
            .compose(v -> trash("sel-u", "sel1-m1", "sel2-m1"))
            .compose(v -> threadsOf("sel-u"))
            .onSuccess(threads -> {
                context.assertEquals("sel2-t,sel3-t", threads);
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** What another participant sees must neither be changed nor keep the thread of the user who trashed. */
    @Test
    public void trashShouldIgnoreOtherParticipants(TestContext context) {
        final Async async = context.async();
        thread("oth-t", "oth-m1")
            .compose(v -> link("oth-u1", "oth-t", "oth-m1"))
            .compose(v -> link("oth-u2", "oth-t", "oth-m1"))
            .compose(v -> trash("oth-u1", "oth-m1"))
            .compose(v -> threadsOf("oth-u1"))
            .compose(threads -> {
                context.assertEquals("", threads);
                return threadsOf("oth-u2");
            })
            .onSuccess(threads -> {
                context.assertEquals("oth-t", threads);
                async.complete();
            })
            .onFailure(context::fail);
    }

    /** A visible message outside any thread made the former NOT IN comparison null, so nothing was ever unlinked. */
    @Test
    public void trashShouldUnlinkThreadDespiteMessageWithoutThread(TestContext context) {
        final Async async = context.async();
        thread("nul-t", "nul-m1")
            .compose(v -> link("nul-u", "nul-t", "nul-m1"))
            .compose(v -> raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date) VALUES ('" + id("nul-m2") + "', 'b', 'sender', '[]', 'SENT', 1000)"))
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id, is_recipient, msg_state, msg_date) VALUES ('" + id("nul-u") + "', '" + id("nul-m2") + "', true, 'SENT', 1000)"))
            .compose(v -> trash("nul-u", "nul-m1"))
            .compose(v -> threadsOf("nul-u"))
            .onSuccess(threads -> {
                context.assertEquals("", threads);
                async.complete();
            })
            .onFailure(context::fail);
    }
}
