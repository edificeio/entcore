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

package org.entcore.conversation.service.impl;

import java.lang.reflect.Proxy;

import org.entcore.common.sql.Sql;
import org.entcore.common.storage.Storage;
import org.entcore.test.TestHelper;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.testcontainers.containers.PostgreSQLContainer;

import io.vertx.core.AbstractVerticle;
import io.vertx.core.Context;
import io.vertx.core.DeploymentOptions;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

/**
 * What the repair of the HDF data taught about DeleteOrphan (IMPULS-6054) : order of the deletions, original bodies,
 * behaviour on a timeout, count of what remains.
 */
@RunWith(VertxUnitRunner.class)
public class DeleteOrphanBatchesTest {

    private static final TestHelper test = TestHelper.helper();
    static final String SCHEMA = "conversation";
    private static final int SQL_TIMEOUT = 1000;

    @ClassRule
    public static PostgreSQLContainer<?> pgContainer = test.database().createPostgreSQLContainer();

    private static DeleteOrphan deleteOrphan;
    private static Context deleteOrphanContext;

    /** Message and user ids are UUIDs since usermessages_v2. */
    private static final String U1 = "dddddddd-0000-0000-0000-000000000001";
    private static final String PARENT = "eeeeeeee-0000-0000-0000-000000000001";
    private static final String REPLY = "eeeeeeee-0000-0000-0000-000000000002";
    private static final String REPLY_TO_REPLY = "eeeeeeee-0000-0000-0000-000000000003";
    private static final String HELD_REPLY = "eeeeeeee-0000-0000-0000-000000000004";

    @BeforeClass
    public static void setUp(TestContext context) throws Exception {
        // 027-fix-app-rights.sql grants default privileges for this role, which the test container does not have.
        pgContainer.execInContainer("psql", "-U", pgContainer.getUsername(), "-d", pgContainer.getDatabaseName(),
                "-c", "CREATE ROLE \"web-education\"");
        test.database().initPostgreSQL(context, pgContainer, SCHEMA);
        // One entity per batch, so that a parent and its reply never go in the same statement.
        final JsonObject config = new JsonObject().put("orphans-killer",
                new JsonObject().put("batch-size", 1).put("max-batches", 10).put("sql-timeout", SQL_TIMEOUT));
        test.vertx().deployVerticle(new AbstractVerticle() {
            @Override
            public void start() {
                deleteOrphan = new DeleteOrphan(storage());
                deleteOrphanContext = vertx.getOrCreateContext();
            }
        }, new DeploymentOptions().setConfig(config), context.asyncAssertSuccess());
    }

    @Before
    public void cleanTables(TestContext context) {
        raw("TRUNCATE conversation.messages, conversation.originalmessages, conversation.usermessages_v2, "
                + "conversation.threads, conversation.userthreads, conversation.attachments, "
                + "conversation.usermessagesattachments CASCADE").onComplete(context.asyncAssertSuccess());
    }

    @SuppressWarnings("unchecked")
    private static Storage storage() {
        return (Storage) Proxy.newProxyInstance(Storage.class.getClassLoader(), new Class<?>[]{Storage.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "removeFile":
                        ((Handler<JsonObject>) args[1]).handle(new JsonObject().put("status", "ok"));
                        return null;
                    case "toString":
                        return "storage";
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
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

    private Future<Void> runDeleteOrphan() {
        final Promise<Void> promise = Promise.promise();
        deleteOrphanContext.runOnContext(v -> deleteOrphan.deleteOrphanEntitiesInBatches().onComplete(promise));
        return promise.future();
    }

    private Future<Void> pause(long millis) {
        final Promise<Void> promise = Promise.promise();
        test.vertx().setTimer(millis, t -> promise.complete());
        return promise.future();
    }

    private Future<JsonArray> insertOrphanAttachments(int count) {
        return raw("INSERT INTO conversation.attachments (id, name, charset, filename, \"contentType\", "
                + "\"contentTransferEncoding\", size, orphan) "
                + "SELECT 'a' || n, 'n', 'c', 'f', 't', 'e', 1, true FROM generate_series(1, " + count + ") n");
    }

    private Future<JsonArray> insertOrphanThreads(int count) {
        return raw("INSERT INTO conversation.threads (id, date, \"from\", \"to\", orphan) "
                + "SELECT 't' || n, n, 'u', '[]', true FROM generate_series(1, " + count + ") n");
    }

    @Test
    public void orphanRepliesShouldGoBeforeTheirParentWithoutBeingRewritten(TestContext context) {
        raw("INSERT INTO conversation.messages (id, parent_id, body, \"from\", \"to\", state, date, orphan) VALUES "
                + "('" + PARENT + "', NULL, 'b', 'u', '[]', 'SENT', 1, true), "
                + "('" + REPLY + "', '" + PARENT + "', 'b', 'u', '[]', 'SENT', 2, true), "
                + "('" + REPLY_TO_REPLY + "', '" + REPLY + "', 'b', 'u', '[]', 'SENT', 3, true), "
                + "('" + HELD_REPLY + "', '" + PARENT + "', 'b', 'u', '[]', 'SENT', 4, false)")
            .compose(v -> raw("INSERT INTO conversation.usermessages_v2 (user_id, message_id) VALUES ('" + U1 + "', '" + HELD_REPLY + "')"))
            .compose(v -> raw("INSERT INTO conversation.originalmessages (message_id, body) VALUES "
                + "('" + PARENT + "', 'o'), ('" + REPLY + "', 'o'), ('" + HELD_REPLY + "', 'o')"))
            .compose(v -> raw("CREATE TABLE conversation.rewritten (id VARCHAR(36))"))
            .compose(v -> raw("CREATE FUNCTION conversation.recordRewrite() RETURNS TRIGGER AS $$ BEGIN "
                + "INSERT INTO conversation.rewritten VALUES (OLD.id); RETURN NULL; END $$ LANGUAGE plpgsql"))
            .compose(v -> raw("CREATE TRIGGER recordRewrite_trigger AFTER UPDATE ON conversation.messages "
                + "FOR EACH ROW EXECUTE PROCEDURE conversation.recordRewrite()"))
            .compose(v -> runDeleteOrphan())
            .compose(v -> raw("SELECT id, parent_id FROM conversation.messages"))
            .compose(messages -> {
                context.assertEquals(new JsonArray().add(new JsonArray().add(HELD_REPLY).addNull()), messages,
                    "Only the reply still held must stay, without its parent");
                return raw("SELECT id FROM conversation.rewritten");
            })
            .compose(rewritten -> {
                context.assertEquals(new JsonArray().add(new JsonArray().add(HELD_REPLY)), rewritten,
                    "An orphan reply must be deleted before its parent, not rewritten by the foreign key first");
                return raw("SELECT message_id FROM conversation.originalmessages");
            })
            .onComplete(context.asyncAssertSuccess(originals ->
                context.assertEquals(new JsonArray().add(new JsonArray().add(HELD_REPLY)), originals,
                    "The original body must go with its message, and only with it")));
    }

    @Test
    public void timeoutShouldCancelTheBatchAndStopThere(TestContext context) {
        // Each deletion of a thread outlasts the timeout. A sequence is not rolled back : it counts the attempts.
        raw("CREATE SEQUENCE conversation.attempts")
            .compose(v -> raw("CREATE FUNCTION conversation.slowDelete() RETURNS TRIGGER AS $$ BEGIN "
                + "PERFORM nextval('conversation.attempts'); PERFORM pg_sleep(2); RETURN OLD; END $$ LANGUAGE plpgsql"))
            .compose(v -> raw("CREATE TRIGGER slowDelete_trigger BEFORE DELETE ON conversation.threads "
                + "FOR EACH ROW EXECUTE PROCEDURE conversation.slowDelete()"))
            .compose(v -> insertOrphanThreads(3))
            .compose(v -> insertOrphanAttachments(1))
            .compose(v -> runDeleteOrphan())
            // Long enough for a statement left running in the database to end.
            .compose(v -> pause(2500))
            .compose(v -> raw("SELECT count(*), (SELECT last_value FROM conversation.attempts), "
                + "(SELECT count(*) FROM conversation.attachments) FROM conversation.threads"))
            .compose(counts -> raw("DROP TRIGGER slowDelete_trigger ON conversation.threads").map(counts))
            .onComplete(context.asyncAssertSuccess(counts ->
                context.assertEquals(new JsonArray().add(new JsonArray().add(3L).add(1L).add(0L)), counts,
                    "Expected : threads all rolled back, a single attempt, attachments still processed")));
    }

    @Test
    public void repliesShouldBeSearchedByParentWhenStatisticsAreOutdated(TestContext context) {
        raw("INSERT INTO conversation.messages (id, parent_id, body, \"from\", \"to\", state, date) "
                + "SELECT md5('m' || n)::uuid::text, CASE WHEN n > 1000 THEN md5('m' || (n - 1000))::uuid::text END, 'b', 'u', '[]', 'SENT', n "
                + "FROM generate_series(1, 3000) n")
            .compose(v -> raw("ANALYZE conversation.messages"))
            // As after a purge : many messages flagged since the last ANALYZE.
            .compose(v -> raw("UPDATE conversation.messages SET orphan = TRUE WHERE date > 1500"))
            .compose(v -> raw("EXPLAIN " + DeleteOrphan.DELETE_ORPHAN_MESSAGE.replace("?", "500")))
            .onComplete(context.asyncAssertSuccess(plan ->
                context.assertTrue(plan.encode().contains("idx_parent_id on messages r"), plan.encodePrettily())));
    }

    @Test
    public void remainingOrphansShouldBeCounted(TestContext context) {
        raw("INSERT INTO conversation.messages (id, body, \"from\", \"to\", state, date, orphan) VALUES "
                + "('" + PARENT + "', 'b', 'u', '[]', 'SENT', 1, true), ('" + REPLY + "', 'b', 'u', '[]', 'SENT', 1, true), "
                + "('" + HELD_REPLY + "', 'b', 'u', '[]', 'SENT', 1, false)")
            .compose(v -> insertOrphanThreads(1))
            .compose(v -> insertOrphanAttachments(3))
            .compose(v -> deleteOrphan.countRemainingOrphans())
            .onComplete(context.asyncAssertSuccess(counts ->
                context.assertEquals(new JsonArray().add(2L).add(1L).add(3L), counts, "messages, threads, attachments")));
    }
}
